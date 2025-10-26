package appeals.v1.service;

import appeals.v1.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import appeals.v1.entity.EventEntity;
import appeals.v1.mapper.EventMapper;
import appeals.v1.repository.CaseRepository;
import appeals.v1.repository.EventRepository;
import io.grpc.Status;
import io.quarkus.grpc.GrpcService;
import io.smallrye.mutiny.Multi;
import io.smallrye.mutiny.Uni;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;

@GrpcService
public class EventsGrpcService implements EventsService {

    private static final Logger log = LoggerFactory.getLogger(EventsGrpcService.class);

    @Inject
    EventRepository eventRepository;

    @Inject
    CaseRepository caseRepository;

    @Inject
    EventMapper eventMapper;

    @Override
    @Transactional
    public Uni<Event> createEvent(CreateEventRequest request) {
        log.info("createEvent() called - hasEvent: {}", request.hasEvent());

        if (!request.hasEvent()) {
            log.warn("No event in request");
            return Uni.createFrom().failure(
                Status.INVALID_ARGUMENT.withDescription("event is required").asRuntimeException()
            );
        }

        Event event = request.getEvent();
        log.info("Event details - case_name: {}, visibility: {}, payload: {}, runId: {}, stepSeq: {}",
            event.getCaseName(), event.getVisibility(), event.getPayloadCase(),
            event.getRunId(), event.getStepSeq());

        // Validate case exists
        if (event.getCaseName().isEmpty()) {
            log.warn("case_name is empty");
            return Uni.createFrom().failure(
                Status.INVALID_ARGUMENT.withDescription("case_name is required").asRuntimeException()
            );
        }

        // Extract case ID and verify it exists
        String caseName = event.getCaseName();
        String caseId = caseName.startsWith("cases/") ? caseName.substring("cases/".length()) : "";

        if (caseId.isEmpty() || caseRepository.findByIdOptional(caseId).isEmpty()) {
            log.warn("Case not found: {}", caseName);
            return Uni.createFrom().failure(
                Status.NOT_FOUND.withDescription("Case not found: " + caseName).asRuntimeException()
            );
        }

        log.debug("Case {} exists, creating event entity...", caseName);

        // Create event entity
        EventEntity eventEntity = eventMapper.toEntity(event, caseName);
        log.debug("Event entity created - runId: {}, stepSeq: {}, payloadType: {}",
            eventEntity.runId, eventEntity.stepSeq, eventEntity.payloadType);

        // createEvent handles idempotency via run_id + step_seq
        log.debug("Calling eventRepository.createEvent()...");
        EventEntity persisted = eventRepository.createEvent(eventEntity);

        log.info("Event persisted - id: {}, offset: {}, payloadType: {}",
            persisted.id, persisted.offset, persisted.payloadType);

        Event result = eventMapper.toProto(persisted);
        log.info("Returning event proto - name: {}, offset: {}", result.getName(), result.getOffset());

        return Uni.createFrom().item(result);
    }

    @Override
    public Uni<Event> getEvent(GetEventRequest request) {
        if (request.getName().isEmpty()) {
            return Uni.createFrom().failure(
                Status.INVALID_ARGUMENT.withDescription("name is required").asRuntimeException()
            );
        }

        // Extract event ID from name (events/{id})
        if (!request.getName().startsWith("events/")) {
            return Uni.createFrom().failure(
                Status.INVALID_ARGUMENT
                    .withDescription("Invalid event name format: " + request.getName())
                    .asRuntimeException()
            );
        }

        String id = request.getName().substring("events/".length());
        if (id.isEmpty()) {
            return Uni.createFrom().failure(
                Status.INVALID_ARGUMENT
                    .withDescription("Invalid event name format: " + request.getName())
                    .asRuntimeException()
            );
        }

        return eventRepository.findByIdOptional(id)
            .map(entity -> Uni.createFrom().item(eventMapper.toProto(entity)))
            .orElseGet(() -> Uni.createFrom().failure(
                Status.NOT_FOUND
                    .withDescription("Event not found: " + request.getName())
                    .asRuntimeException()
            ));
    }

    @Override
    public Uni<ListEventsResponse> listEvents(ListEventsRequest request) {
        // Validate case_name filter is provided
        if (request.getFilter().isEmpty() || !request.getFilter().contains("case_name=")) {
            return Uni.createFrom().failure(
                Status.INVALID_ARGUMENT
                    .withDescription("filter with case_name is required")
                    .asRuntimeException()
            );
        }

        // Parse case_name from filter (simple parsing for "case_name=cases/xyz")
        String caseName = extractCaseNameFromFilter(request.getFilter());
        if (caseName == null) {
            return Uni.createFrom().failure(
                Status.INVALID_ARGUMENT
                    .withDescription("Invalid filter format - expected 'case_name=cases/{id}'")
                    .asRuntimeException()
            );
        }

        int pageSize = request.getPageSize() > 0 ? request.getPageSize() : 50;
        if (pageSize > 100) {
            pageSize = 100; // Max page size
        }

        long sinceOffset = 0;
        if (!request.getPageToken().isEmpty()) {
            try {
                sinceOffset = Long.parseLong(request.getPageToken());
            } catch (NumberFormatException e) {
                return Uni.createFrom().failure(
                    Status.INVALID_ARGUMENT.withDescription("Invalid page_token").asRuntimeException()
                );
            }
        }

        var events = eventRepository.findByCase(caseName, sinceOffset, pageSize);

        ListEventsResponse.Builder responseBuilder = ListEventsResponse.newBuilder();
        events.forEach(entity -> responseBuilder.addEvents(eventMapper.toProto(entity)));

        // Set next page token (last offset) if there are more results
        if (events.size() == pageSize && !events.isEmpty()) {
            long lastOffset = events.get(events.size() - 1).offset;
            responseBuilder.setNextPageToken(String.valueOf(lastOffset));
        }

        return Uni.createFrom().item(responseBuilder.build());
    }

    @Override
    public Multi<StreamCaseEventsResponse> streamCaseEvents(StreamCaseEventsRequest request) {
        if (request.getName().isEmpty()) {
            return Multi.createFrom().failure(
                Status.INVALID_ARGUMENT.withDescription("name (case name) is required").asRuntimeException()
            );
        }

        // Stream ALL events for the specific case using MongoDB change streams
        return eventRepository.streamEventsByCase(request.getName())
            .map(eventEntity -> StreamCaseEventsResponse.newBuilder()
                .setEvent(eventMapper.toProto(eventEntity))
                .build());
    }

    /**
     * Extract case_name from filter string
     * Expected format: "case_name=cases/{id}" or "case_name = cases/{id}"
     */
    private String extractCaseNameFromFilter(String filter) {
        if (filter == null || filter.isEmpty()) {
            return null;
        }

        // Simple parser for "case_name=cases/xyz" or "case_name = cases/xyz"
        String[] parts = filter.split("=");
        if (parts.length != 2) {
            return null;
        }

        String key = parts[0].trim();
        String value = parts[1].trim();

        if (!"case_name".equals(key)) {
            return null;
        }

        // Remove quotes if present
        value = value.replace("\"", "").replace("'", "");

        if (!value.startsWith("cases/")) {
            return null;
        }

        return value;
    }
}

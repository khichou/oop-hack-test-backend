package appeals.v1.service;

import appeals.v1.*;
import appeals.v1.entity.CaseEntity;
import appeals.v1.entity.EventEntity;
import appeals.v1.mapper.CaseMapper;
import appeals.v1.repository.CaseRepository;
import appeals.v1.repository.EventRepository;
import com.google.protobuf.FieldMask;
import io.grpc.Status;
import io.quarkus.grpc.GrpcService;
import io.smallrye.mutiny.Multi;
import io.smallrye.mutiny.Uni;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;

import java.time.Instant;
import java.util.List;

@GrpcService
public class CasesGrpcService implements CasesService {

    @Inject
    CaseRepository caseRepository;

    @Inject
    EventRepository eventRepository;

    @Inject
    CaseMapper caseMapper;

    @Override
    @Transactional
    public Uni<Case> createCase(CreateCaseRequest request) {
        if (!request.hasCaseParam()) {
            return Uni.createFrom().failure(
                Status.INVALID_ARGUMENT.withDescription("case is required").asRuntimeException()
            );
        }

        Case caseProto = request.getCaseParam();

        // Validate required fields
        if (caseProto.getClaim().isEmpty()) {
            return Uni.createFrom().failure(
                Status.INVALID_ARGUMENT.withDescription("claim is required").asRuntimeException()
            );
        }

        // Create case entity
        CaseEntity caseEntity = caseMapper.toEntity(caseProto);
        caseRepository.persist(caseEntity);

        return Uni.createFrom().item(caseMapper.toProto(caseEntity));
    }

    @Override
    public Uni<Case> getCase(GetCaseRequest request) {
        if (request.getName().isEmpty()) {
            return Uni.createFrom().failure(
                Status.INVALID_ARGUMENT.withDescription("name is required").asRuntimeException()
            );
        }

        return Uni.createFrom().optional(
            caseMapper.extractIdFromName(request.getName())
                .flatMap(id -> caseRepository.findByIdOptional(id)
                    .map(caseMapper::toProto))
        ).onItem().ifNull().failWith(() ->
            Status.NOT_FOUND
                .withDescription("Case not found: " + request.getName())
                .asRuntimeException()
        );
    }

    @Override
    public Uni<ListCasesResponse> listCases(ListCasesRequest request) {
        int pageSize = request.getPageSize() > 0 ? request.getPageSize() : 50;
        if (pageSize > 100) {
            pageSize = 100; // Max page size
        }

        int pageIndex = 0;
        if (!request.getPageToken().isEmpty()) {
            try {
                pageIndex = Integer.parseInt(request.getPageToken());
            } catch (NumberFormatException e) {
                return Uni.createFrom().failure(
                    Status.INVALID_ARGUMENT.withDescription("Invalid page_token").asRuntimeException()
                );
            }
        }

        var cases = caseRepository.findPaginated(pageIndex, pageSize);

        ListCasesResponse.Builder responseBuilder = ListCasesResponse.newBuilder();
        cases.forEach(entity -> responseBuilder.addCases(caseMapper.toProto(entity)));

        // Set next page token if there are more results
        if (cases.size() == pageSize) {
            responseBuilder.setNextPageToken(String.valueOf(pageIndex + 1));
        }

        return Uni.createFrom().item(responseBuilder.build());
    }

    @Override
    @Transactional
    public Uni<Case> patchCase(PatchCaseRequest request) {
        if (!request.hasCaseParam()) {
            return Uni.createFrom().failure(
                Status.INVALID_ARGUMENT.withDescription("case is required").asRuntimeException()
            );
        }

        Case caseUpdate = request.getCaseParam();
        if (caseUpdate.getName().isEmpty()) {
            return Uni.createFrom().failure(
                Status.INVALID_ARGUMENT.withDescription("case.name is required").asRuntimeException()
            );
        }

        return Uni.createFrom().optional(
            caseMapper.extractIdFromName(caseUpdate.getName())
                .map(id -> {
                    CaseEntity existing = caseRepository.findByIdOptional(id)
                        .orElseThrow(() -> Status.NOT_FOUND
                            .withDescription("Case not found: " + caseUpdate.getName())
                            .asRuntimeException());

                    // Apply field mask updates
                    applyFieldMask(existing, caseUpdate, request.getUpdateMask());

                    // Update with ETag check
                    String expectedEtag = request.getIfMatch();
                    if (expectedEtag.isEmpty()) {
                        expectedEtag = existing.etag;
                    }

                    try {
                        CaseEntity updated = caseRepository.updateWithEtag(existing, expectedEtag);
                        return caseMapper.toProto(updated);
                    } catch (IllegalStateException e) {
                        throw Status.ABORTED
                            .withDescription("Concurrent modification detected - ETag mismatch")
                            .asRuntimeException();
                    }
                })
        ).onItem().ifNull().failWith(() ->
            Status.INVALID_ARGUMENT
                .withDescription("Invalid case name format: " + caseUpdate.getName())
                .asRuntimeException()
        );
    }

    @Override
    public Multi<StreamCasesResponse> streamCases(StreamCasesRequest request) {
        // Stream case updates using MongoDB change streams
        return caseRepository.streamCaseUpdates()
            .map(caseEntity -> {
                // Get latest event info for this case
                String lastMessagePreview = "";
                int unreadCount = 0;
                long latestOffset = 0;

                List<EventEntity> events = eventRepository.findByCase(
                    caseEntity.getResourceName(),
                    0,
                    1
                );

                if (!events.isEmpty()) {
                    EventEntity latestEvent = events.get(0);
                    latestOffset = latestEvent.offset != null ? latestEvent.offset : 0;

                    // Extract preview from latest chat message
                    if ("CHAT_MESSAGE".equals(latestEvent.payloadType)) {
                        Object text = latestEvent.payloadData.get("text");
                        if (text != null) {
                            String fullText = text.toString();
                            lastMessagePreview = fullText.length() > 100
                                ? fullText.substring(0, 100) + "..."
                                : fullText;
                        }
                    }
                }

                // Build CaseIndex
                CaseIndex caseIndex = caseMapper.toCaseIndex(
                    caseEntity,
                    lastMessagePreview,
                    unreadCount,
                    latestOffset
                );

                return StreamCasesResponse.newBuilder()
                    .setUpsert(caseIndex)
                    .setOffset(latestOffset)
                    .build();
            });
    }

    private void applyFieldMask(CaseEntity entity, Case updates, FieldMask fieldMask) {
        if (fieldMask.getPathsList().isEmpty()) {
            // Update all fields if no mask provided
            if (!updates.getState().equals(Case.State.STATE_UNSPECIFIED)) {
                entity.state = updates.getState().name();
            }
            if (!updates.getOwner().isEmpty()) {
                entity.owner = updates.getOwner();
            }
            if (!updates.getSummary().isEmpty()) {
                entity.summary = updates.getSummary();
            }
            if (updates.hasDueTime()) {
                entity.dueTime = Instant.ofEpochSecond(
                    updates.getDueTime().getSeconds(),
                    updates.getDueTime().getNanos()
                );
            }
        } else {
            // Update only specified fields
            for (String path : fieldMask.getPathsList()) {
                switch (path) {
                    case "state":
                        if (!updates.getState().equals(Case.State.STATE_UNSPECIFIED)) {
                            entity.state = updates.getState().name();
                        }
                        break;
                    case "owner":
                        entity.owner = updates.getOwner();
                        break;
                    case "summary":
                        entity.summary = updates.getSummary();
                        break;
                    case "due_time":
                        if (updates.hasDueTime()) {
                            entity.dueTime = Instant.ofEpochSecond(
                                updates.getDueTime().getSeconds(),
                                updates.getDueTime().getNanos()
                            );
                        }
                        break;
                    case "artifacts":
                        // Handle artifact updates
                        entity.artifacts.clear();
                        updates.getArtifactsList().forEach(artifact -> {
                            var doc = new appeals.v1.entity.ArtifactDocument();
                            doc.id = artifact.getId();
                            doc.kind = artifact.getKind().name();
                            doc.title = artifact.getTitle();
                            doc.uri = artifact.getUri();
                            doc.mimeType = artifact.getMimeType();
                            doc.sha256 = artifact.getSha256();
                            doc.sizeBytes = artifact.getSizeBytes();
                            doc.source = artifact.getSource().name();
                            doc.scanStatus = artifact.getScanStatus().name();
                            doc.supersedes = artifact.getSupersedes();
                            doc.createdAt = artifact.hasCreatedAt()
                                ? Instant.ofEpochSecond(
                                    artifact.getCreatedAt().getSeconds(),
                                    artifact.getCreatedAt().getNanos()
                                  )
                                : Instant.now();
                            entity.artifacts.add(doc);
                        });
                        break;
                }
            }
        }
    }
}

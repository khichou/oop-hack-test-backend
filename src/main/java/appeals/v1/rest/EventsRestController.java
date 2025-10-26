package appeals.v1.rest;

import appeals.v1.*;
import com.google.protobuf.util.JsonFormat;
import io.quarkus.grpc.GrpcService;
import io.smallrye.common.annotation.Blocking;
import io.smallrye.mutiny.Uni;
import jakarta.inject.Inject;
import jakarta.ws.rs.*;
import jakarta.ws.rs.core.MediaType;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

@Path("/api/v1/events")
@Produces(MediaType.APPLICATION_JSON)
@Consumes(MediaType.APPLICATION_JSON)
@Blocking
public class EventsRestController {

    private static final Logger log = LoggerFactory.getLogger(EventsRestController.class);

    @Inject
    @GrpcService
    EventsService eventsService;

    private final JsonFormat.Parser jsonParser = JsonFormat.parser()
        .ignoringUnknownFields();

    private final JsonFormat.Printer jsonPrinter = JsonFormat.printer()
        .omittingInsignificantWhitespace();

    @POST
    public Uni<String> createEvent(String jsonBody) {
        log.info("POST /api/v1/events - Received request body: {}", jsonBody);

        return Uni.createFrom().item(() -> {
            try {
                log.debug("Parsing JSON into Event proto...");
                Event.Builder eventBuilder = Event.newBuilder();
                jsonParser.merge(jsonBody, eventBuilder);
                Event event = eventBuilder.build();

                log.info("Parsed Event - case_name: {}, visibility: {}, has payload: {}",
                    event.getCaseName(),
                    event.getVisibility(),
                    event.getPayloadCase());

                CreateEventRequest request = CreateEventRequest.newBuilder()
                    .setEvent(event)
                    .build();

                log.debug("Created CreateEventRequest, calling gRPC service...");
                return request;
            } catch (Exception e) {
                log.error("Failed to parse request JSON: {}", jsonBody, e);
                throw new RuntimeException("Failed to parse request", e);
            }
        }).flatMap(request -> {
            log.debug("Invoking eventsService.createEvent()...");
            return eventsService.createEvent(request);
        }).map(event -> {
              try {
                  log.info("Event created successfully - name: {}, offset: {}",
                      event.getName(), event.getOffset());
                  String json = jsonPrinter.print(event);
                  log.debug("Returning JSON response: {}", json);
                  return json;
              } catch (Exception e) {
                  log.error("Failed to serialize event response", e);
                  throw new RuntimeException("Failed to serialize event", e);
              }
          });
    }

    @GET
    @Path("/{id}")
    public Uni<String> getEvent(@PathParam("id") String id) {
        GetEventRequest request = GetEventRequest.newBuilder()
            .setName("events/" + id)
            .build();

        return eventsService.getEvent(request)
            .map(event -> {
                try {
                    return jsonPrinter.print(event);
                } catch (Exception e) {
                    throw new RuntimeException("Failed to serialize event", e);
                }
            });
    }

    @GET
    public Uni<String> listEvents(
            @QueryParam("filter") String filter,
            @QueryParam("page_size") Integer pageSize,
            @QueryParam("page_token") String pageToken) {

        if (filter == null || filter.isEmpty()) {
            throw new BadRequestException("filter query parameter is required (e.g., case_name=cases/{id})");
        }

        ListEventsRequest.Builder requestBuilder = ListEventsRequest.newBuilder()
            .setFilter(filter);

        if (pageSize != null) {
            requestBuilder.setPageSize(pageSize);
        }
        if (pageToken != null) {
            requestBuilder.setPageToken(pageToken);
        }

        return eventsService.listEvents(requestBuilder.build())
            .map(response -> {
                try {
                    return jsonPrinter.print(response);
                } catch (Exception e) {
                    throw new RuntimeException("Failed to serialize list response", e);
                }
            });
    }
}

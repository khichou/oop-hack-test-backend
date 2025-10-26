package appeals.v1.rest;

import appeals.v1.*;
import com.google.protobuf.util.JsonFormat;
import io.quarkus.grpc.GrpcService;
import io.smallrye.mutiny.Multi;
import jakarta.inject.Inject;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;
import org.jboss.resteasy.reactive.RestStreamElementType;

/**
 * REST controller providing Server-Sent Events (SSE) endpoints
 * for real-time streaming to web clients
 */
@Path("/api/v1")
public class StreamingController {

    @Inject
    @GrpcService
    CasesService casesService;

    @Inject
    @GrpcService
    EventsService eventsService;

    private final JsonFormat.Printer jsonPrinter = JsonFormat.printer()
        .omittingInsignificantWhitespace();

    /**
     * Stream case updates as Server-Sent Events
     * GET /api/v1/stream/cases
     */
    @GET
    @Path("/stream/cases")
    @Produces(MediaType.SERVER_SENT_EVENTS)
    @RestStreamElementType(MediaType.APPLICATION_JSON)
    public Multi<String> streamCases() {
        StreamCasesRequest request = StreamCasesRequest.newBuilder().build();

        return casesService.streamCases(request)
            .map(response -> {
                try {
                    return jsonPrinter.print(response);
                } catch (Exception e) {
                    throw new RuntimeException("Failed to serialize StreamCasesResponse", e);
                }
            });
    }

    /**
     * Stream events for a specific case as Server-Sent Events
     * GET /api/v1/stream/events?name=cases/{id}
     * Simplified: returns ALL events for the case, then watches for new ones
     */
    @GET
    @Path("/stream/events")
    @Produces(MediaType.SERVER_SENT_EVENTS)
    @RestStreamElementType(MediaType.APPLICATION_JSON)
    public Multi<String> streamCaseEvents(@QueryParam("name") String caseName) {

        if (caseName == null || caseName.isEmpty()) {
            return Multi.createFrom().failure(
                new IllegalArgumentException("name query parameter is required (case name)")
            );
        }

        StreamCaseEventsRequest request = StreamCaseEventsRequest.newBuilder()
            .setName(caseName)
            .build();

        return eventsService.streamCaseEvents(request)
            .map(response -> {
                try {
                    return jsonPrinter.print(response);
                } catch (Exception e) {
                    throw new RuntimeException("Failed to serialize StreamCaseEventsResponse", e);
                }
            });
    }
}

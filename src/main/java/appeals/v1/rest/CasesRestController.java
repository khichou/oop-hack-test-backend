package appeals.v1.rest;

import appeals.v1.*;
import com.google.protobuf.FieldMask;
import com.google.protobuf.util.JsonFormat;
import io.quarkus.grpc.GrpcService;
import io.smallrye.common.annotation.Blocking;
import io.smallrye.mutiny.Uni;
import jakarta.inject.Inject;
import jakarta.ws.rs.*;
import jakarta.ws.rs.core.MediaType;

@Path("/api/v1/cases")
@Produces(MediaType.APPLICATION_JSON)
@Consumes(MediaType.APPLICATION_JSON)
@Blocking
public class CasesRestController {

    @Inject
    @GrpcService
    CasesService casesService;

    private final JsonFormat.Parser jsonParser = JsonFormat.parser()
        .ignoringUnknownFields();

    private final JsonFormat.Printer jsonPrinter = JsonFormat.printer()
        .omittingInsignificantWhitespace();

    @POST
    public Uni<String> createCase(String jsonBody) {
        return Uni.createFrom().item(() -> {
            try {
                Case.Builder caseBuilder = Case.newBuilder();
                jsonParser.merge(jsonBody, caseBuilder);

                CreateCaseRequest request = CreateCaseRequest.newBuilder()
                    .setCaseParam(caseBuilder.build())
                    .build();

                return request;
            } catch (Exception e) {
                throw new RuntimeException("Failed to parse request", e);
            }
        }).flatMap(casesService::createCase)
          .map(caseProto -> {
              try {
                  return jsonPrinter.print(caseProto);
              } catch (Exception e) {
                  throw new RuntimeException("Failed to serialize case", e);
              }
          });
    }

    @GET
    @Path("/{id}")
    public Uni<String> getCase(@PathParam("id") String id) {
        GetCaseRequest request = GetCaseRequest.newBuilder()
            .setName("cases/" + id)
            .build();

        return casesService.getCase(request)
            .map(caseProto -> {
                try {
                    return jsonPrinter.print(caseProto);
                } catch (Exception e) {
                    throw new RuntimeException("Failed to serialize case", e);
                }
            });
    }

    @GET
    public Uni<String> listCases(
            @QueryParam("page_size") Integer pageSize,
            @QueryParam("page_token") String pageToken) {

        ListCasesRequest.Builder requestBuilder = ListCasesRequest.newBuilder();

        if (pageSize != null) {
            requestBuilder.setPageSize(pageSize);
        }
        if (pageToken != null) {
            requestBuilder.setPageToken(pageToken);
        }

        return casesService.listCases(requestBuilder.build())
            .map(response -> {
                try {
                    return jsonPrinter.print(response);
                } catch (Exception e) {
                    throw new RuntimeException("Failed to serialize list response", e);
                }
            });
    }

    @PATCH
    @Path("/{id}")
    public Uni<String> patchCase(
            @PathParam("id") String id,
            @QueryParam("update_mask") String updateMask,
            @QueryParam("if_match") String ifMatch,
            String jsonBody) {

        return Uni.createFrom().item(() -> {
            try {
                Case.Builder caseBuilder = Case.newBuilder()
                    .setName("cases/" + id);
                jsonParser.merge(jsonBody, caseBuilder);

                PatchCaseRequest.Builder requestBuilder = PatchCaseRequest.newBuilder()
                    .setCaseParam(caseBuilder.build());

                if (updateMask != null && !updateMask.isEmpty()) {
                    String[] paths = updateMask.split(",");
                    requestBuilder.setUpdateMask(
                        FieldMask.newBuilder().addAllPaths(java.util.Arrays.asList(paths))
                    );
                }

                if (ifMatch != null && !ifMatch.isEmpty()) {
                    requestBuilder.setIfMatch(ifMatch);
                }

                return requestBuilder.build();
            } catch (Exception e) {
                throw new RuntimeException("Failed to parse request", e);
            }
        }).flatMap(casesService::patchCase)
          .map(caseProto -> {
              try {
                  return jsonPrinter.print(caseProto);
              } catch (Exception e) {
                  throw new RuntimeException("Failed to serialize case", e);
              }
          });
    }
}

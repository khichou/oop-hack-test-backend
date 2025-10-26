package appeals.v1.rest;

import appeals.v1.*;
import com.google.protobuf.util.JsonFormat;
import io.quarkus.grpc.GrpcService;
import io.smallrye.common.annotation.Blocking;
import io.smallrye.mutiny.Uni;
import jakarta.inject.Inject;
import jakarta.ws.rs.*;
import jakarta.ws.rs.core.MediaType;

@Path("/api/v1/claims")
@Produces(MediaType.APPLICATION_JSON)
@Consumes(MediaType.APPLICATION_JSON)
@Blocking
public class ClaimsRestController {

    @Inject
    @GrpcService
    ClaimsService claimsService;

    private final JsonFormat.Parser jsonParser = JsonFormat.parser()
        .ignoringUnknownFields();

    private final JsonFormat.Printer jsonPrinter = JsonFormat.printer()
        .omittingInsignificantWhitespace();

    @POST
    public Uni<String> createClaim(String jsonBody) {
        return Uni.createFrom().item(() -> {
            try {
                Claim.Builder claimBuilder = Claim.newBuilder();
                jsonParser.merge(jsonBody, claimBuilder);

                CreateClaimRequest request = CreateClaimRequest.newBuilder()
                    .setClaim(claimBuilder.build())
                    .build();

                return request;
            } catch (Exception e) {
                throw new RuntimeException("Failed to parse request", e);
            }
        }).flatMap(claimsService::createClaim)
          .map(claim -> {
              try {
                  return jsonPrinter.print(claim);
              } catch (Exception e) {
                  throw new RuntimeException("Failed to serialize claim", e);
              }
          });
    }

    @GET
    @Path("/{id}")
    public Uni<String> getClaim(@PathParam("id") String id) {
        GetClaimRequest request = GetClaimRequest.newBuilder()
            .setName("claims/" + id)
            .build();

        return claimsService.getClaim(request)
            .map(claim -> {
                try {
                    return jsonPrinter.print(claim);
                } catch (Exception e) {
                    throw new RuntimeException("Failed to serialize claim", e);
                }
            });
    }

    @GET
    public Uni<String> listClaims(
            @QueryParam("page_size") Integer pageSize,
            @QueryParam("page_token") String pageToken) {

        ListClaimsRequest.Builder requestBuilder = ListClaimsRequest.newBuilder();

        if (pageSize != null) {
            requestBuilder.setPageSize(pageSize);
        }
        if (pageToken != null) {
            requestBuilder.setPageToken(pageToken);
        }

        return claimsService.listClaims(requestBuilder.build())
            .map(response -> {
                try {
                    return jsonPrinter.print(response);
                } catch (Exception e) {
                    throw new RuntimeException("Failed to serialize list response", e);
                }
            });
    }
}

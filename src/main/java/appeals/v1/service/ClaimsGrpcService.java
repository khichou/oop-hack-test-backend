package appeals.v1.service;

import appeals.v1.*;
import appeals.v1.entity.CaseEntity;
import appeals.v1.entity.ClaimEntity;
import appeals.v1.entity.EventEntity;
import appeals.v1.mapper.CaseMapper;
import appeals.v1.mapper.ClaimMapper;
import appeals.v1.mapper.EventMapper;
import appeals.v1.repository.CaseRepository;
import appeals.v1.repository.ClaimRepository;
import appeals.v1.repository.EventRepository;
import io.grpc.Status;
import io.quarkus.grpc.GrpcService;
import io.smallrye.mutiny.Uni;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;

import java.time.Instant;
import java.util.HashMap;
import java.util.Map;

@GrpcService
public class ClaimsGrpcService implements ClaimsService {

    @Inject
    ClaimRepository claimRepository;

    @Inject
    CaseRepository caseRepository;

    @Inject
    EventRepository eventRepository;

    @Inject
    ClaimMapper claimMapper;

    @Inject
    CaseMapper caseMapper;

    @Inject
    EventMapper eventMapper;

    @Override
    @Transactional
    public Uni<Claim> createClaim(CreateClaimRequest request) {
        if (!request.hasClaim()) {
            return Uni.createFrom().failure(
                Status.INVALID_ARGUMENT.withDescription("claim is required").asRuntimeException()
            );
        }

        Claim claim = request.getClaim();

        // Validate required fields
        if (claim.getPayerId().isEmpty()) {
            return Uni.createFrom().failure(
                Status.INVALID_ARGUMENT.withDescription("payer_id is required").asRuntimeException()
            );
        }
        if (claim.getMemberId().isEmpty()) {
            return Uni.createFrom().failure(
                Status.INVALID_ARGUMENT.withDescription("member_id is required").asRuntimeException()
            );
        }
        if (claim.getProviderId().isEmpty()) {
            return Uni.createFrom().failure(
                Status.INVALID_ARGUMENT.withDescription("provider_id is required").asRuntimeException()
            );
        }

        // Create claim entity
        ClaimEntity claimEntity = claimMapper.toEntity(claim);
        claimRepository.persist(claimEntity);

        // Auto-create case if claim is denied
        if (claim.getDenied()) {
            createCaseForDeniedClaim(claimEntity);
        }

        return Uni.createFrom().item(claimMapper.toProto(claimEntity));
    }

    @Override
    public Uni<Claim> getClaim(GetClaimRequest request) {
        if (request.getName().isEmpty()) {
            return Uni.createFrom().failure(
                Status.INVALID_ARGUMENT.withDescription("name is required").asRuntimeException()
            );
        }

        return Uni.createFrom().optional(
            claimMapper.extractIdFromName(request.getName())
                .flatMap(id -> claimRepository.findByIdOptional(id)
                    .map(claimMapper::toProto))
        ).onItem().ifNull().failWith(() ->
            Status.NOT_FOUND
                .withDescription("Claim not found: " + request.getName())
                .asRuntimeException()
        );
    }

    @Override
    public Uni<ListClaimsResponse> listClaims(ListClaimsRequest request) {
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

        var claims = claimRepository.findPaginated(pageIndex, pageSize);

        ListClaimsResponse.Builder responseBuilder = ListClaimsResponse.newBuilder();
        claims.forEach(entity -> responseBuilder.addClaims(claimMapper.toProto(entity)));

        // Set next page token if there are more results
        if (claims.size() == pageSize) {
            responseBuilder.setNextPageToken(String.valueOf(pageIndex + 1));
        }

        return Uni.createFrom().item(responseBuilder.build());
    }

    /**
     * Auto-create a Case and initial StatusChange event when claim is denied
     */
    private void createCaseForDeniedClaim(ClaimEntity claimEntity) {
        // Create Case
        CaseEntity caseEntity = new CaseEntity();
        caseEntity.claim = claimEntity.getResourceName();
        caseEntity.state = Case.State.PROCESSING.name();
        caseEntity.owner = ""; // Will be assigned later
        caseEntity.summary = "Appeal for denied claim " + claimEntity.getResourceName();
        caseEntity.dueTime = null; // Will be set later
        caseEntity.createTime = Instant.now();
        caseEntity.updateTime = Instant.now();
        caseEntity.generateEtag();

        caseRepository.persist(caseEntity);

        // Create initial StatusChange event
        EventEntity eventEntity = new EventEntity();
        eventEntity.caseName = caseEntity.getResourceName();
        eventEntity.createTime = Instant.now();
        eventEntity.runId = null; // No agent run yet
        eventEntity.stepSeq = null;
        eventEntity.visibility = Event.Visibility.AUDIT.name();
        eventEntity.payloadType = "STATUS_CHANGE";

        Map<String, Object> payloadData = new HashMap<>();
        payloadData.put("from", Case.State.STATE_UNSPECIFIED.name());
        payloadData.put("to", Case.State.PROCESSING.name());
        eventEntity.payloadData = payloadData;

        eventRepository.createEvent(eventEntity);
    }
}

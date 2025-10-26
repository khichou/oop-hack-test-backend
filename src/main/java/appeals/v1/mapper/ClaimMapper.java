package appeals.v1.mapper;

import appeals.v1.Claim;
import appeals.v1.entity.ClaimEntity;
import com.google.protobuf.Timestamp;
import jakarta.enterprise.context.ApplicationScoped;
import org.bson.types.ObjectId;

import java.time.Instant;
import java.util.Optional;

@ApplicationScoped
public class ClaimMapper {

    public Claim toProto(ClaimEntity entity) {
        return Claim.newBuilder()
                .setName(entity.getResourceName())
                .setPayerId(entity.payerId != null ? entity.payerId : "")
                .setMemberId(entity.memberId != null ? entity.memberId : "")
                .setProviderId(entity.providerId != null ? entity.providerId : "")
                .setDenied(entity.denied)
                .setCreateTime(toTimestamp(entity.createTime))
                .setUpdateTime(toTimestamp(entity.updateTime))
                .build();
    }

    public ClaimEntity toEntity(Claim claim) {
        ClaimEntity entity = new ClaimEntity();
        entity.payerId = claim.getPayerId();
        entity.memberId = claim.getMemberId();
        entity.providerId = claim.getProviderId();
        entity.denied = claim.getDenied();
        entity.createTime = Instant.now();
        entity.updateTime = Instant.now();
        return entity;
    }

    public Optional<String> extractIdFromName(String name) {
        if (name == null || name.isEmpty() || !name.startsWith("claims/")) {
            return Optional.empty();
        }
        String id = name.substring("claims/".length());
        return id.isEmpty() ? Optional.empty() : Optional.of(id);
    }

    private Timestamp toTimestamp(Instant instant) {
        if (instant == null) {
            return Timestamp.getDefaultInstance();
        }
        return Timestamp.newBuilder()
                .setSeconds(instant.getEpochSecond())
                .setNanos(instant.getNano())
                .build();
    }
}

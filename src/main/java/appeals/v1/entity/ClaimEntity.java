package appeals.v1.entity;

import io.quarkus.mongodb.panache.common.MongoEntity;
import io.quarkus.mongodb.panache.PanacheMongoEntityBase;
import org.bson.types.ObjectId;

import java.time.Instant;

@MongoEntity(collection = "claims")
public class ClaimEntity extends PanacheMongoEntityBase {

    public ObjectId id;
    public String payerId;
    public String memberId;
    public String providerId;
    public boolean denied;
    public Instant createTime;
    public Instant updateTime;

    public ClaimEntity() {
    }

    public String getResourceName() {
        return "claims/" + id.toString();
    }
}

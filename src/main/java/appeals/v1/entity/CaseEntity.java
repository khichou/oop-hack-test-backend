package appeals.v1.entity;

import io.quarkus.mongodb.panache.common.MongoEntity;
import io.quarkus.mongodb.panache.PanacheMongoEntityBase;
import org.bson.types.ObjectId;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

@MongoEntity(collection = "cases")
public class CaseEntity extends PanacheMongoEntityBase {

    public ObjectId id;
    public String claim; // Reference to Claim resource name
    public String state; // PROCESSING, PENDING_PROVIDER, READY_FOR_REVIEW, SUBMITTED, CLOSED
    public Instant dueTime;
    public String owner;
    public String summary;
    public List<ArtifactDocument> artifacts = new ArrayList<>();
    public Instant createTime;
    public Instant updateTime;
    public String etag; // For optimistic concurrency

    public CaseEntity() {
    }

    public String getResourceName() {
        return "cases/" + id.toString();
    }

    public void generateEtag() {
        // Simple ETag: hash of state + updateTime + artifacts count
        this.etag = String.format("%s-%d-%d", state, updateTime.toEpochMilli(), artifacts.size());
    }
}

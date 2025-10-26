package appeals.v1.entity;

import io.quarkus.mongodb.panache.common.MongoEntity;
import io.quarkus.mongodb.panache.PanacheMongoEntityBase;
import org.bson.types.ObjectId;

import java.time.Instant;
import java.util.Map;

@MongoEntity(collection = "events")
public class EventEntity extends PanacheMongoEntityBase {

    public ObjectId id;
    public String caseName; // Parent case resource name
    public Long offset; // Monotonic global offset
    public Instant createTime;
    public String runId;
    public Integer stepSeq;
    public String visibility; // AUDIT, DEBUG

    // Polymorphic payload - store as type + data map
    public String payloadType; // CHAT_MESSAGE, STATUS_CHANGE, ARTIFACT_ADDED, TOOL_RUN, NOTE, etc.
    public Map<String, Object> payloadData;

    public EventEntity() {
    }

    public String getResourceName() {
        return caseName + "/events/" + id.toString();
    }
}

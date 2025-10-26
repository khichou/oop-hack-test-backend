package appeals.v1.mapper;

import appeals.v1.*;
import appeals.v1.entity.EventEntity;
import com.google.protobuf.Timestamp;
import jakarta.enterprise.context.ApplicationScoped;

import java.time.Instant;
import java.util.*;

@ApplicationScoped
public class EventMapper {

    public Event toProto(EventEntity entity) {
        Event.Builder builder = Event.newBuilder()
                .setName(entity.getResourceName())
                .setCaseName(entity.caseName != null ? entity.caseName : "")
                .setOffset(entity.offset != null ? entity.offset : 0)
                .setCreateTime(toTimestamp(entity.createTime))
                .setRunId(entity.runId != null ? entity.runId : "")
                .setStepSeq(entity.stepSeq != null ? entity.stepSeq : 0)
                .setVisibility(mapVisibility(entity.visibility));

        // Map polymorphic payload
        if (entity.payloadType != null && entity.payloadData != null) {
            setPayload(builder, entity.payloadType, entity.payloadData);
        }

        return builder.build();
    }

    public EventEntity toEntity(Event event, String caseName) {
        EventEntity entity = new EventEntity();
        entity.caseName = caseName;
        entity.createTime = Instant.now();
        entity.runId = event.getRunId();
        entity.stepSeq = event.getStepSeq();
        entity.visibility = event.getVisibility().name();

        // Extract payload type and data
        extractPayload(event, entity);

        return entity;
    }

    private void setPayload(Event.Builder builder, String type, Map<String, Object> data) {
        switch (type) {
            case "CHAT_MESSAGE":
                builder.setChatMessage(ChatMessage.newBuilder()
                        .setRole(ChatMessage.Role.valueOf((String) data.getOrDefault("role", "ROLE_UNSPECIFIED")))
                        .setText((String) data.getOrDefault("text", ""))
                        .build());
                break;
            case "STATUS_CHANGE":
                builder.setStatusChange(StatusChange.newBuilder()
                        .setFrom(Case.State.valueOf((String) data.getOrDefault("from", "STATE_UNSPECIFIED")))
                        .setTo(Case.State.valueOf((String) data.getOrDefault("to", "STATE_UNSPECIFIED")))
                        .build());
                break;
            case "NOTE":
                builder.setNote(Note.newBuilder()
                        .setText((String) data.getOrDefault("text", ""))
                        .build());
                break;
            // Add other payload types as needed
        }
    }

    private void extractPayload(Event event, EventEntity entity) {
        Map<String, Object> data = new HashMap<>();

        switch (event.getPayloadCase()) {
            case CHAT_MESSAGE:
                entity.payloadType = "CHAT_MESSAGE";
                data.put("role", event.getChatMessage().getRole().name());
                data.put("text", event.getChatMessage().getText());
                data.put("attachment_ids", event.getChatMessage().getAttachmentIdsList());
                break;
            case STATUS_CHANGE:
                entity.payloadType = "STATUS_CHANGE";
                data.put("from", event.getStatusChange().getFrom().name());
                data.put("to", event.getStatusChange().getTo().name());
                break;
            case NOTE:
                entity.payloadType = "NOTE";
                data.put("text", event.getNote().getText());
                break;
            case TOOL_RUN:
                entity.payloadType = "TOOL_RUN";
                data.put("tool", event.getToolRun().getTool());
                data.put("input_json", event.getToolRun().getInputJson());
                data.put("output_ref", event.getToolRun().getOutputRef());
                data.put("latency_ms", event.getToolRun().getLatencyMs());
                data.put("status", event.getToolRun().getStatus().name());
                break;
            default:
                entity.payloadType = "UNKNOWN";
        }

        entity.payloadData = data;
    }

    private Event.Visibility mapVisibility(String visibility) {
        if (visibility == null) return Event.Visibility.VISIBILITY_UNSPECIFIED;
        try {
            return Event.Visibility.valueOf(visibility);
        } catch (IllegalArgumentException e) {
            return Event.Visibility.VISIBILITY_UNSPECIFIED;
        }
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

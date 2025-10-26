package appeals.v1.mapper;

import appeals.v1.*;
import appeals.v1.entity.ArtifactDocument;
import appeals.v1.entity.CaseEntity;
import com.google.protobuf.Timestamp;
import jakarta.enterprise.context.ApplicationScoped;

import java.time.Instant;
import java.util.Optional;
import java.util.stream.Collectors;

@ApplicationScoped
public class CaseMapper {

    public Case toProto(CaseEntity entity) {
        Case.Builder builder = Case.newBuilder()
                .setName(entity.getResourceName())
                .setClaim(entity.claim != null ? entity.claim : "")
                .setState(mapState(entity.state))
                .setOwner(entity.owner != null ? entity.owner : "")
                .setSummary(entity.summary != null ? entity.summary : "")
                .setEtag(entity.etag != null ? entity.etag : "")
                .setCreateTime(toTimestamp(entity.createTime))
                .setUpdateTime(toTimestamp(entity.updateTime));

        if (entity.dueTime != null) {
            builder.setDueTime(toTimestamp(entity.dueTime));
        }

        entity.artifacts.stream()
                .map(this::artifactToProto)
                .forEach(builder::addArtifacts);

        return builder.build();
    }

    public CaseEntity toEntity(Case caseProto) {
        CaseEntity entity = new CaseEntity();
        entity.claim = caseProto.getClaim();
        entity.state = caseProto.getState().name();
        entity.owner = caseProto.getOwner();
        entity.summary = caseProto.getSummary();
        entity.dueTime = caseProto.hasDueTime() ? fromTimestamp(caseProto.getDueTime()) : null;
        entity.createTime = Instant.now();
        entity.updateTime = Instant.now();

        entity.artifacts = caseProto.getArtifactsList().stream()
                .map(this::artifactToDocument)
                .collect(Collectors.toList());

        entity.generateEtag();
        return entity;
    }

    public CaseIndex toCaseIndex(CaseEntity entity, String lastMessagePreview, int unreadCount, long latestOffset) {
        return CaseIndex.newBuilder()
                .setCaseName(entity.getResourceName())
                .setState(mapState(entity.state))
                .setUpdatedAt(toTimestamp(entity.updateTime))
                .setEtag(entity.etag != null ? entity.etag : "")
                .setDueTime(entity.dueTime != null ? toTimestamp(entity.dueTime) : Timestamp.getDefaultInstance())
                .setLastMessagePreview(lastMessagePreview != null ? lastMessagePreview : "")
                .setUnreadFromProvider(unreadCount)
                .setLatestEventOffset(latestOffset)
                .build();
    }

    public Optional<String> extractIdFromName(String name) {
        if (name == null || name.isEmpty() || !name.startsWith("cases/")) {
            return Optional.empty();
        }
        String id = name.substring("cases/".length());
        return id.isEmpty() ? Optional.empty() : Optional.of(id);
    }

    private Case.State mapState(String state) {
        if (state == null) return Case.State.STATE_UNSPECIFIED;
        try {
            return Case.State.valueOf(state);
        } catch (IllegalArgumentException e) {
            return Case.State.STATE_UNSPECIFIED;
        }
    }

    private Artifact artifactToProto(ArtifactDocument doc) {
        Artifact.Builder builder = Artifact.newBuilder()
                .setId(doc.id != null ? doc.id : "")
                .setKind(mapArtifactKind(doc.kind))
                .setTitle(doc.title != null ? doc.title : "")
                .setUri(doc.uri != null ? doc.uri : "")
                .setMimeType(doc.mimeType != null ? doc.mimeType : "")
                .setSha256(doc.sha256 != null ? doc.sha256 : "")
                .setSource(mapSource(doc.source))
                .setScanStatus(mapScanStatus(doc.scanStatus))
                .setSupersedes(doc.supersedes != null ? doc.supersedes : "");

        if (doc.sizeBytes != null) {
            builder.setSizeBytes(doc.sizeBytes);
        }
        if (doc.createdAt != null) {
            builder.setCreatedAt(toTimestamp(doc.createdAt));
        }

        return builder.build();
    }

    private ArtifactDocument artifactToDocument(Artifact artifact) {
        ArtifactDocument doc = new ArtifactDocument();
        doc.id = artifact.getId();
        doc.kind = artifact.getKind().name();
        doc.title = artifact.getTitle();
        doc.uri = artifact.getUri();
        doc.mimeType = artifact.getMimeType();
        doc.sha256 = artifact.getSha256();
        doc.sizeBytes = artifact.getSizeBytes();
        doc.source = artifact.getSource().name();
        doc.scanStatus = artifact.getScanStatus().name();
        doc.supersedes = artifact.getSupersedes();
        doc.createdAt = artifact.hasCreatedAt() ? fromTimestamp(artifact.getCreatedAt()) : Instant.now();
        return doc;
    }

    private Artifact.Kind mapArtifactKind(String kind) {
        if (kind == null) return Artifact.Kind.KIND_UNSPECIFIED;
        try {
            return Artifact.Kind.valueOf(kind);
        } catch (IllegalArgumentException e) {
            return Artifact.Kind.KIND_UNSPECIFIED;
        }
    }

    private Artifact.Source mapSource(String source) {
        if (source == null) return Artifact.Source.SOURCE_UNSPECIFIED;
        try {
            return Artifact.Source.valueOf(source);
        } catch (IllegalArgumentException e) {
            return Artifact.Source.SOURCE_UNSPECIFIED;
        }
    }

    private Artifact.ScanStatus mapScanStatus(String status) {
        if (status == null) return Artifact.ScanStatus.SCAN_STATUS_UNSPECIFIED;
        try {
            return Artifact.ScanStatus.valueOf(status);
        } catch (IllegalArgumentException e) {
            return Artifact.ScanStatus.SCAN_STATUS_UNSPECIFIED;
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

    private Instant fromTimestamp(Timestamp timestamp) {
        return Instant.ofEpochSecond(timestamp.getSeconds(), timestamp.getNanos());
    }
}

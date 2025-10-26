package appeals.v1.entity;

import java.time.Instant;

/**
 * Embedded document for artifacts within a Case
 */
public class ArtifactDocument {
    public String id;
    public String kind; // AGENT_DRAFT, EHR_DOC, PROVIDER_UPLOAD, WEB_STUDY, PAYER_RESPONSE
    public String title;
    public String uri;
    public String mimeType;
    public String sha256;
    public Long sizeBytes;
    public String source; // AGENT, PROVIDER, SYSTEM
    public String scanStatus; // PENDING, CLEAN, BLOCKED
    public String supersedes;
    public Instant createdAt;

    public ArtifactDocument() {
    }
}

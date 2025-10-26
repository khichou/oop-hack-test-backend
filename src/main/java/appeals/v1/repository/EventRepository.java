package appeals.v1.repository;

import appeals.v1.entity.EventEntity;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import com.mongodb.client.MongoClient;
import com.mongodb.client.model.Filters;
import com.mongodb.client.model.FindOneAndUpdateOptions;
import com.mongodb.client.model.ReturnDocument;
import com.mongodb.client.model.Updates;
import io.quarkus.mongodb.panache.PanacheMongoRepository;
import io.quarkus.panache.common.Page;
import io.smallrye.mutiny.Multi;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.bson.types.ObjectId;

import java.util.List;
import java.util.Optional;

@ApplicationScoped
public class EventRepository implements PanacheMongoRepository<EventEntity> {

    private static final Logger log = LoggerFactory.getLogger(EventRepository.class);

    @Inject
    MongoClient mongoClient;

    private static final String SEQUENCE_COLLECTION = "sequences";

    public Optional<EventEntity> findByIdOptional(String id) {
        if (!ObjectId.isValid(id)) {
            return Optional.empty();
        }
        return findByIdOptional(new ObjectId(id));
    }

    /**
     * Generate next monotonic offset for events
     */
    public long getNextOffset() {
        var db = mongoClient.getDatabase("appeals_db");
        var seqCollection = db.getCollection(SEQUENCE_COLLECTION);

        Bson filter = Filters.eq("_id", "event_offset");
        Bson update = Updates.inc("value", 1L);
        FindOneAndUpdateOptions options = new FindOneAndUpdateOptions()
                .upsert(true)
                .returnDocument(ReturnDocument.AFTER);

        Document result = seqCollection.findOneAndUpdate(filter, update, options);
        return result.getLong("value");
    }

    /**
     * Create event with idempotency check via run_id + step_seq
     */
    public EventEntity createEvent(EventEntity event) {
        log.info("createEvent() called - runId: {}, stepSeq: {}, payloadType: {}",
            event.runId, event.stepSeq, event.payloadType);

        // Check for existing event with same run_id + step_seq
        // IMPORTANT: Only use idempotency if runId is actually provided (non-empty)
        if (event.runId != null && !event.runId.isEmpty() && event.stepSeq != null) {
            log.debug("Checking for existing event with runId: {}, stepSeq: {}", event.runId, event.stepSeq);
            EventEntity existing = find("runId = ?1 and stepSeq = ?2", event.runId, event.stepSeq)
                    .firstResult();
            if (existing != null) {
                log.warn("IDEMPOTENCY HIT - Returning existing event id: {}, offset: {}",
                    existing.id, existing.offset);
                return existing; // Idempotent
            }
            log.debug("No existing event found - creating new event");
        } else {
            log.debug("No runId/stepSeq (runId='{}', stepSeq={}) - creating new event without idempotency check",
                event.runId, event.stepSeq);
        }

        // Assign monotonic offset
        long newOffset = getNextOffset();
        event.offset = newOffset;
        log.info("Assigned offset: {}, persisting event...", newOffset);

        persist(event);
        log.info("Event persisted successfully - id: {}, offset: {}", event.id, event.offset);

        return event;
    }

    public List<EventEntity> findByCase(String caseName, long sinceOffset, int pageSize) {
        return find("caseName = ?1 and offset > ?2", caseName, sinceOffset)
                .page(Page.ofSize(pageSize))
                .list();
    }

    /**
     * Stream events for a specific case using MongoDB change streams
     * Simplified: emits ALL existing events, then watches for new changes
     */
    public Multi<EventEntity> streamEventsByCase(String caseName) {
        var collection = mongoClient
                .getDatabase("appeals_db")
                .getCollection("events", EventEntity.class);

        return Multi.createFrom().emitter(emitter -> {
            // Run on separate thread to avoid blocking
            new Thread(() -> {
                try {
                    // Step 1: Emit ALL existing events for this case (sorted by offset)
                    var existingEvents = collection.find(Filters.eq("caseName", caseName))
                        .sort(new Document("offset", 1));

                    long maxOffsetSeen = 0;
                    for (EventEntity event : existingEvents) {
                        if (emitter.isCancelled()) {
                            return;
                        }
                        emitter.emit(event);
                        if (event.offset > maxOffsetSeen) {
                            maxOffsetSeen = event.offset;
                        }
                    }

                    // Step 2: Watch for new changes
                    final long watchOffset = maxOffsetSeen;
                    try (var cursor = collection.watch()
                            .fullDocument(com.mongodb.client.model.changestream.FullDocument.UPDATE_LOOKUP)
                            .iterator()) {

                        while (cursor.hasNext() && !emitter.isCancelled()) {
                            var change = cursor.next();
                            EventEntity event = change.getFullDocument();
                            if (event != null && event.caseName.equals(caseName) && event.offset > watchOffset) {
                                emitter.emit(event);
                            }
                        }
                    }
                    emitter.complete();
                } catch (Exception e) {
                    if (!emitter.isCancelled()) {
                        emitter.fail(e);
                    }
                }
            }, "event-stream-thread-" + caseName).start();
        });
    }
}

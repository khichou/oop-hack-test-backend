package appeals.v1.repository;

import appeals.v1.entity.CaseEntity;
import com.mongodb.client.model.changestream.ChangeStreamDocument;
import io.quarkus.mongodb.panache.PanacheMongoRepository;
import io.quarkus.panache.common.Page;
import io.smallrye.mutiny.Multi;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import com.mongodb.client.MongoClient;
import org.bson.Document;
import org.bson.types.ObjectId;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

@ApplicationScoped
public class CaseRepository implements PanacheMongoRepository<CaseEntity> {

    @Inject
    MongoClient mongoClient;

    public Optional<CaseEntity> findByIdOptional(String id) {
        if (!ObjectId.isValid(id)) {
            return Optional.empty();
        }
        return findByIdOptional(new ObjectId(id));
    }

    public List<CaseEntity> findPaginated(int pageIndex, int pageSize) {
        return findAll()
                .page(Page.of(pageIndex, pageSize))
                .list();
    }

    public CaseEntity updateWithEtag(CaseEntity entity, String expectedEtag) {
        if (!expectedEtag.equals(entity.etag)) {
            throw new IllegalStateException("ETag mismatch - concurrent modification detected");
        }
        entity.updateTime = Instant.now();
        entity.generateEtag();
        update(entity);
        return entity;
    }

    /**
     * Stream case changes using MongoDB change streams
     * First emits all existing cases, then watches for new changes
     */
    public Multi<CaseEntity> streamCaseUpdates() {
        var collection = mongoClient
                .getDatabase("appeals_db")
                .getCollection("cases", CaseEntity.class);

        return Multi.createFrom().emitter(emitter -> {
            // Run on separate thread to avoid blocking
            new Thread(() -> {
                try {
                    // Step 1: Emit all existing cases
                    for (CaseEntity caseEntity : collection.find()) {
                        if (emitter.isCancelled()) {
                            return;
                        }
                        emitter.emit(caseEntity);
                    }

                    // Step 2: Watch for new changes and updates
                    try (var cursor = collection.watch()
                            .fullDocument(com.mongodb.client.model.changestream.FullDocument.UPDATE_LOOKUP)
                            .iterator()) {

                        while (cursor.hasNext() && !emitter.isCancelled()) {
                            var change = cursor.next();
                            CaseEntity doc = change.getFullDocument();
                            if (doc != null) {
                                emitter.emit(doc);
                            }
                        }
                    }
                    emitter.complete();
                } catch (Exception e) {
                    if (!emitter.isCancelled()) {
                        emitter.fail(e);
                    }
                }
            }, "case-stream-thread").start();
        });
    }
}

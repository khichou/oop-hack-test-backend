package appeals.v1.repository;

import appeals.v1.entity.ClaimEntity;
import io.quarkus.mongodb.panache.PanacheMongoRepository;
import io.quarkus.panache.common.Page;
import jakarta.enterprise.context.ApplicationScoped;
import org.bson.types.ObjectId;

import java.util.List;
import java.util.Optional;

@ApplicationScoped
public class ClaimRepository implements PanacheMongoRepository<ClaimEntity> {

    public Optional<ClaimEntity> findByIdOptional(String id) {
        if (!ObjectId.isValid(id)) {
            return Optional.empty();
        }
        return findByIdOptional(new ObjectId(id));
    }

    public List<ClaimEntity> findPaginated(int pageIndex, int pageSize) {
        return findAll()
                .page(Page.of(pageIndex, pageSize))
                .list();
    }

    public List<ClaimEntity> findDeniedClaims() {
        return list("denied", true);
    }
}

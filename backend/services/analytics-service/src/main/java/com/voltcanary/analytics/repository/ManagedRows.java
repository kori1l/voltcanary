package com.voltcanary.analytics.repository;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import java.util.Collection;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;

/** Row operations that need the persistence context and that Spring Data does not offer. */
@Repository
@RequiredArgsConstructor
public class ManagedRows {

    private final EntityManager entityManager;

    /** Reads the stored values again, for example after a row lock was obtained. */
    public void reload(Object row) {
        entityManager.refresh(row);
    }

    /** Later changes of the object are not written to the database. */
    public void detach(Object row) {
        entityManager.detach(row);
    }

    /** Increases the revision at commit even without a change; an older reader then fails. */
    public void claimRevision(Object row) {
        entityManager.lock(row, LockModeType.OPTIMISTIC_FORCE_INCREMENT);
    }

    public void insertAll(Collection<?> rows) {
        rows.forEach(entityManager::persist);
    }

    /** Inserts the row or replaces the stored one with the same id. */
    public void save(Object row) {
        entityManager.merge(row);
    }
}

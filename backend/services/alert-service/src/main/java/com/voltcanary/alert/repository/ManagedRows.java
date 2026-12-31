package com.voltcanary.alert.repository;

/** Control over rows that the persistence context may hold with an older state. */
public interface ManagedRows {
    /** Reads the row again. Needed after a lock, because the query returns a loaded row as it was. */
    void refresh(Object row);

    /** Makes the row a plain value, so that later changes to it are not written. */
    void detach(Object row);
}

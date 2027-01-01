package com.voltcanary.alert.repository;

import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;

@RequiredArgsConstructor
class ManagedRowsImpl implements ManagedRows {

    private final EntityManager entityManager;

    @Override
    public void refresh(Object row) {
        entityManager.refresh(row);
    }

    @Override
    public void detach(Object row) {
        entityManager.detach(row);
    }
}

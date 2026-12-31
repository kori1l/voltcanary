package com.voltcanary.identity.repository;

import com.voltcanary.identity.domain.User;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import lombok.RequiredArgsConstructor;

/** Spring Data adds this fragment to {@link UserRepository}. */
@RequiredArgsConstructor
class UserRevisionGuardImpl implements UserRevisionGuard {

    private final EntityManager entities;

    @Override
    public void requireUnchangedAtCommit(User user) {
        entities.lock(user, LockModeType.OPTIMISTIC);
    }
}

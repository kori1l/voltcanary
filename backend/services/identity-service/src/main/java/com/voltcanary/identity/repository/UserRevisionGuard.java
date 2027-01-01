package com.voltcanary.identity.repository;

import com.voltcanary.identity.domain.User;

public interface UserRevisionGuard {
    /** The commit fails when another transaction has changed the user in the meantime. */
    void requireUnchangedAtCommit(User user);
}

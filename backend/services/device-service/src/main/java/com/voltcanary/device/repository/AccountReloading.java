package com.voltcanary.device.repository;

import com.voltcanary.device.domain.Account;

public interface AccountReloading {
    /** Replaces the values of an account that this transaction read before it got the lock. */
    void reload(Account account);
}

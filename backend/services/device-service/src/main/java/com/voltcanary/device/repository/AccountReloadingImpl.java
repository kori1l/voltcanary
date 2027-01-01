package com.voltcanary.device.repository;

import com.voltcanary.device.domain.Account;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;

/** Spring Data adds this fragment to {@link AccountRepository}. */
@RequiredArgsConstructor
class AccountReloadingImpl implements AccountReloading {

    private final EntityManager entities;

    @Override
    public void reload(Account account) {
        entities.refresh(account);
    }
}

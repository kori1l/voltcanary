package com.voltcanary.device.service;

import com.voltcanary.device.commercial.Agreements;
import com.voltcanary.device.domain.Account;
import com.voltcanary.device.repository.AccountRepository;
import com.voltcanary.device.repository.AccountRowRepository;
import java.time.Clock;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Concurrent first requests converge to the one account owned by this user. */
@Service
@RequiredArgsConstructor
public class AccountProvisioning {

    private final AccountRowRepository rows;
    private final AccountRepository repository;
    private final Agreements agreements;
    private final Clock clock;

    @Transactional
    public Account ensure(UUID userId, String email) {
        String name = email == null || email.isBlank() ? "Personal account" : email + " account";
        rows.insertPersonalIfAbsent(userId, name, clock.instant());
        var account = repository
            .findByUserId(userId)
            .orElseThrow(() ->
                new IllegalStateException("Account provisioning did not produce an account")
            );
        agreements.trial(account.getId());
        return account;
    }
}

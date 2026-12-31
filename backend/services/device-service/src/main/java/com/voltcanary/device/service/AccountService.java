package com.voltcanary.device.service;

import com.voltcanary.common.events.identity.AccountStatus;
import com.voltcanary.device.domain.Account;
import com.voltcanary.device.domain.DeviceFailure;
import com.voltcanary.device.dto.AccountResponse;
import com.voltcanary.device.exception.AccountInactiveException;
import com.voltcanary.device.i18n.DeviceMessages;
import com.voltcanary.device.repository.AccountRepository;
import com.voltcanary.device.security.AuthenticatedUser;
import com.voltcanary.device.workspace.OrganizationPermissions;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class AccountService {

    private final AccountRepository accountRepository;
    private final OrganizationPermissions organizationPermissions;
    private final AccountProvisioning provisioning;
    private final AccountDeletionCleanupService accountDeletionCleanupService;
    private final SourceRuntimeLifecycle sourceRuntimeLifecycle;
    private final Clock clock;

    @Transactional
    public Account currentAccount(AuthenticatedUser user) {
        if (user.workspaceId() != null) {
            var binding = organizationPermissions.require(
                user.id(),
                user.workspaceId(),
                user.capability()
            );
            return accountRepository
                .findById(binding.accountId())
                .filter(account -> account.getStatus() == AccountStatus.ACTIVE)
                .orElseThrow(() ->
                    DeviceFailure.ACTIVE_ACCOUNT_REQUIRED.because("Active account required")
                );
        }
        Account account = accountRepository
            .findByUserId(user.id())
            .orElseGet(() -> createAccount(user));
        requireActive(account);
        return account;
    }

    private static void requireActive(Account account) {
        switch (account.getStatus()) {
            case ACTIVE -> {
            }
            case DISABLED -> throw new AccountInactiveException(
                DeviceMessages.DEVICE_ACCOUNT_DISABLED
            );
            case DELETED -> throw new AccountInactiveException(
                DeviceMessages.DEVICE_ACCOUNT_DELETED
            );
        }
    }

    public AccountResponse toResponse(Account account) {
        return new AccountResponse(
            account.getId(),
            account.getUserId(),
            account.getName(),
            account.getStatus()
        );
    }

    @Transactional
    public Account lockActiveAccount(AuthenticatedUser user) {
        Account selected = currentAccount(user);
        Account account = accountRepository.lockById(selected.getId()).orElseThrow();
        // The lookup may reuse an entity read before a concurrent status change.
        accountRepository.reload(account);
        requireActive(account);
        return account;
    }

    @Transactional
    public Account syncUser(UUID userId, String email, AccountStatus status) {
        Account account = accountRepository
            .lockByUserId(userId)
            .orElseGet(() -> createAccount(userId, email));
        Instant now = clock.instant();
        AccountStatus previousStatus = account.getStatus();
        account.setStatus(status);
        account.setUpdatedAt(now);
        if (status == AccountStatus.DISABLED) {
            account.setDisabledAt(now);
        } else if (status == AccountStatus.DELETED) {
            account.setDeletedAt(now);
            accountDeletionCleanupService.cleanupDeletedAccount(account.getId(), now);
        } else {
            account.setDisabledAt(null);
            account.setDeletedAt(null);
        }
        Account saved = accountRepository.saveAndFlush(account);
        if (previousStatus != status) {
            sourceRuntimeLifecycle.accountChanged(saved.getId());
        } else {
            sourceRuntimeLifecycle.repairInactive(saved.getId(), status);
        }
        return saved;
    }

    @Transactional(readOnly = true)
    public Optional<Account> findByUserId(UUID userId) {
        return accountRepository.findByUserId(userId);
    }

    @Transactional(readOnly = true)
    public List<Account> findByUserIds(List<UUID> userIds) {
        return accountRepository.findByUserIdIn(userIds);
    }

    private Account createAccount(AuthenticatedUser user) {
        return createAccount(user.id(), user.email());
    }

    private Account createAccount(UUID userId, String email) {
        return provisioning.ensure(userId, email);
    }
}

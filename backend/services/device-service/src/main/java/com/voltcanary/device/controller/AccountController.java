package com.voltcanary.device.controller;

import com.voltcanary.common.events.identity.AccountStatus;
import com.voltcanary.common.web.Commercial;
import com.voltcanary.common.web.OrganizationSelection;
import com.voltcanary.device.commercial.UsageLedger;
import com.voltcanary.device.dto.AccountResponse;
import com.voltcanary.device.exception.AccountInactiveException;
import com.voltcanary.device.i18n.DeviceMessages;
import com.voltcanary.device.security.AuthenticatedUserResolver;
import com.voltcanary.device.service.AccountService;
import com.voltcanary.device.workspace.OrganizationAccounts;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/accounts")
@RequiredArgsConstructor
public class AccountController {

    private final AccountService accountService;
    private final OrganizationAccounts organizations;

    private AccountResponse selected(HttpHeaders headers, UUID workspace) {
        var actor = userResolver.resolve(headers);
        var binding = organizations.current(actor.id(), workspace);
        return new AccountResponse(binding.accountId(), null, binding.name(), AccountStatus.ACTIVE);
    }

    private final AuthenticatedUserResolver userResolver;

    private final UsageLedger usage;

    @GetMapping("/current/usage")
    public Commercial.Allowance allowance(@RequestHeader HttpHeaders headers) {
        return usage.allowance(currentAccount(headers).id());
    }

    @GetMapping("/current")
    public AccountResponse currentAccount(@RequestHeader HttpHeaders headers) {
        UUID workspace = OrganizationSelection.from(headers);
        if (workspace != null) {
            return selected(headers, workspace);
        }
        return accountService.toResponse(
            accountService.currentAccount(userResolver.resolve(headers))
        );
    }

    /** Read-only scope inspection for planning; unlike /current, never provisions an account. */
    @GetMapping("/current/scope")
    public AccountResponse currentScope(@RequestHeader HttpHeaders headers) {
        UUID workspace = OrganizationSelection.from(headers);
        if (workspace != null) {
            return selected(headers, workspace);
        }
        var actor = userResolver.resolve(headers);
        var account = accountService
            .findByUserId(actor.id())
            .orElseThrow(() ->
                new ResponseStatusException(HttpStatus.CONFLICT, "ACCOUNT_SETUP_REQUIRED")
            );
        if (account.getStatus() != AccountStatus.ACTIVE) {
            throw new AccountInactiveException(DeviceMessages.ACTIVE_ACCOUNT_REQUIRED);
        }
        return accountService.toResponse(account);
    }
}

package com.voltcanary.device.controller;

import com.voltcanary.common.security.ResourceAction;
import com.voltcanary.device.security.AuthenticatedUserResolver;
import com.voltcanary.device.workspace.SupportDelegation;
import com.voltcanary.device.workspace.SupportGrantRepository.Grant;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
@RequestMapping("/workspaces/{workspace}/resource-accounts/organization/support")
public class SupportDelegationController {

    private final SupportDelegation delegation;
    private final AuthenticatedUserResolver users;

    @PostMapping
    public Grant approve(
        @RequestHeader HttpHeaders headers,
        @PathVariable("workspace") UUID workspace,
        @RequestBody SupportDelegation.Request request
    ) {
        return delegation.approve(users.resolve(headers).id(), workspace, request);
    }

    @GetMapping
    public List<Grant> list(
        @RequestHeader HttpHeaders headers,
        @PathVariable("workspace") UUID workspace
    ) {
        return delegation.list(users.resolve(headers).id(), workspace);
    }

    @DeleteMapping("/{id}")
    public void revoke(
        @RequestHeader HttpHeaders headers,
        @PathVariable("workspace") UUID workspace,
        @PathVariable("id") UUID id
    ) {
        delegation.revoke(users.resolve(headers).id(), workspace, id);
    }

    @GetMapping("/devices/{device}")
    public SupportDelegation.Diagnostic read(
        @RequestHeader HttpHeaders headers,
        @PathVariable("workspace") UUID workspace,
        @PathVariable("device") UUID device
    ) {
        return delegation.read(
            users.resolve(headers),
            workspace,
            device,
            ResourceAction.DEVICE_READ
        );
    }
}

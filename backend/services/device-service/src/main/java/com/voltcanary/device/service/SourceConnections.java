package com.voltcanary.device.service;

import com.voltcanary.common.events.device.DataSourceProtocol;
import com.voltcanary.common.events.device.DeviceStatus;
import com.voltcanary.common.events.identity.AccountStatus;
import com.voltcanary.device.domain.DataSource;
import com.voltcanary.device.domain.Device;
import com.voltcanary.device.domain.DeviceFailure;
import com.voltcanary.device.dto.DataSourceRequest;
import com.voltcanary.device.dto.SourceConnectionMatch;
import com.voltcanary.device.exception.AccountInactiveException;
import com.voltcanary.device.i18n.DeviceMessages;
import com.voltcanary.device.repository.AccountRepository;
import com.voltcanary.device.repository.DataSourceRepository;
import com.voltcanary.device.security.AuthenticatedUser;
import com.voltcanary.device.telemetry.SourceRuntimeMappings;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Finds the sources of an account that already read the same connector target. */
@Service
@RequiredArgsConstructor
public class SourceConnections {

    private final AccountRepository accounts;
    private final DataSourceRepository sources;
    private final SourceRuntimeMappings mappings;

    @Transactional(readOnly = true)
    public List<SourceConnectionMatch> findConnections(
        AuthenticatedUser user,
        DataSourceProtocol protocol,
        Map<String, Object> adapterConfig
    ) {
        var account = accounts
            .findByUserId(user.id())
            .orElseThrow(() -> DeviceFailure.ACCOUNT_SETUP_REQUIRED.withCodeAsMessage());
        if (account.getStatus() != AccountStatus.ACTIVE) {
            throw new AccountInactiveException(DeviceMessages.ACTIVE_ACCOUNT_REQUIRED);
        }
        return ConnectorTarget.from(protocol, adapterConfig)
            .map(target -> connectionMatches(account.getId(), target))
            .orElseGet(List::of);
    }

    private List<SourceConnectionMatch> connectionMatches(UUID accountId, ConnectorTarget target) {
        return sources
            .connectionCandidates(accountId, target.protocol(), DeviceStatus.DECOMMISSIONED)
            .stream()
            .filter(candidate ->
                ConnectorTarget.from(
                    target.protocol(),
                    mappings.objectMap(candidate.getAdapterConfig())
                )
                    .filter(target::equals)
                    .isPresent()
            )
            .map(candidate ->
                new SourceConnectionMatch(
                    candidate.getDeviceId(),
                    candidate.getDeviceName(),
                    candidate.getDataSourceId(),
                    target.kind()
                )
            )
            .toList();
    }

    /** Source writes already hold the account lock through OwnedDevices.lock. */
    void requireNew(Device device, DataSourceRequest request, DataSource previous) {
        var target = ConnectorTarget.from(request.protocol(), request.adapterConfig()).filter(
            value -> value.kind() == SourceConnectionMatch.Kind.SAME_TARGET
        );
        if (target.isEmpty()) {
            return;
        }
        if (
            previous != null &&
            target.equals(
                ConnectorTarget.from(
                    previous.getProtocol(),
                    mappings.objectMap(previous.getAdapterConfigJson())
                )
            )
        ) {
            return;
        }
        UUID previousId = previous == null ? null : previous.getId();
        if (
            connectionMatches(device.getAccountId(), target.get())
                .stream()
                .anyMatch(match -> !Objects.equals(previousId, match.dataSourceId()))
        ) {
            throw DeviceFailure.SOURCE_CONNECTION_ALREADY_BOUND.withCodeAsMessage();
        }
    }
}

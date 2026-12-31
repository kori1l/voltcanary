package com.voltcanary.device.service;

import com.voltcanary.common.business.EnergyMeterDefinition;
import com.voltcanary.common.business.failure.ApplicationFailure;
import com.voltcanary.common.events.identity.AccountStatus;
import com.voltcanary.device.audit.AuditedAction;
import com.voltcanary.device.audit.DeviceAuditService;
import com.voltcanary.device.domain.Account;
import com.voltcanary.device.domain.DeviceFailure;
import com.voltcanary.device.dto.EnergyMeterRequest;
import com.voltcanary.device.repository.DeviceRepository;
import com.voltcanary.device.repository.EnergyMeterRepository;
import com.voltcanary.device.security.AuthenticatedUser;
import java.time.Clock;
import java.time.Instant;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Owner-managed canonical meter revisions; raw measurements and maintenance policies are untouched. */
@Service
@RequiredArgsConstructor
public class EnergyMeterRegistry {

    private final AccountService accounts;
    private final DeviceRepository devices;
    private final EnergyMeterRepository meters;
    private final DeviceAuditService audit;
    private final Clock clock;

    @Transactional(readOnly = true)
    public List<EnergyMeterDefinition> read(AuthenticatedUser actor, UUID deviceId) {
        Account account = ownedAccount(actor, deviceId);
        return meters
            .definitions(account.getId(), List.of(deviceId))
            .getOrDefault(deviceId, List.of());
    }

    @Transactional
    public EnergyMeterDefinition save(
        AuthenticatedUser actor,
        UUID deviceId,
        EnergyMeterRequest request
    ) {
        Account account = ownedAccount(actor, deviceId);
        validate(request);
        if (!meters.lockAccount(account.getId())) throw DeviceFailure.ACCOUNT_SCOPE_CHANGED.because(
            "Account access changed before saving"
        );
        UUID source;
        try {
            source = UUID.fromString(request.sourceId());
        } catch (IllegalArgumentException invalid) {
            throw invalid("Select a canonical registered equipment source");
        }
        if (!meters.sourceOwned(account.getId(), deviceId, source)) throw invalid(
            "Select a source registered to this equipment"
        );
        List<EnergyMeterDefinition> history = meters
            .definitions(account.getId(), List.of(deviceId))
            .getOrDefault(deviceId, List.of());
        EnergyMeterDefinition latest = history.isEmpty() ? null : history.getLast();
        long revision = latest == null ? 0 : latest.revision();
        if (request.expectedRevision() != revision) {
            throw DeviceFailure.ENERGY_METER_CHANGED.because(
                "Meter metadata changed; reload before saving"
            );
        }
        if (
            history.size() >= 32 ||
            (latest != null && !request.effectiveFrom().isAfter(latest.effectiveFrom()))
        ) {
            throw invalid(
                "At most32 ordered meter epochs are supported; replacement starts after the previous epoch"
            );
        }
        validateTopology(request, meters.current(account.getId()), latest);
        EnergyMeterDefinition saved = new EnergyMeterDefinition(
            revision + 1,
            request.physicalMeterId(),
            request.parentPhysicalMeterId(),
            request.sourceId(),
            request.authoritativeMethod(),
            request.maxGapSeconds(),
            request.effectiveFrom(),
            null,
            request.counterEvents() == null ? List.of() : request.counterEvents()
        );
        meters.append(account.getId(), deviceId, saved);
        audit.record(actor, account.getId(), AuditedAction.ENERGY_METER_REVISION, deviceId);
        return saved;
    }

    private Account ownedAccount(AuthenticatedUser actor, UUID deviceId) {
        Account account = accounts
            .findByUserId(actor.id())
            .filter(value -> value.getStatus() == AccountStatus.ACTIVE)
            .orElseThrow(() ->
                DeviceFailure.ACTIVE_ACCOUNT_REQUIRED.because("Active account required")
            );
        if (devices.findByIdAndAccountId(deviceId, account.getId()).isEmpty()) {
            throw DeviceFailure.DEVICE_NOT_FOUND.because("Device not found");
        }
        return account;
    }

    private void validate(EnergyMeterRequest request) {
        if (
            request == null ||
            request.expectedRevision() < 0 ||
            request.physicalMeterId() == null ||
            request.physicalMeterId().equals(request.parentPhysicalMeterId()) ||
            request.sourceId() == null ||
            !request.sourceId().matches("[A-Za-z0-9_.:-]{1,160}") ||
            request.authoritativeMethod() == null ||
            !List.of("COUNTER_DELTA", "POWER_INTEGRAL").contains(request.authoritativeMethod()) ||
            request.maxGapSeconds() < 1 ||
            request.maxGapSeconds() > 86400 ||
            request.effectiveFrom() == null ||
            request.effectiveFrom().isBefore(Instant.EPOCH) ||
            request.effectiveFrom().isAfter(clock.instant()) ||
            (request.counterEvents() != null && request.counterEvents().size() > 32)
        ) {
            throw invalid(
                "Canonical meter/source/method, effective UTC time and bounded gap policy are required"
            );
        }
        Set<Instant> times = new HashSet<>();
        if (request.counterEvents() != null) for (var event : request.counterEvents()) {
            if (
                event == null ||
                event.at() == null ||
                event.at().isBefore(Instant.EPOCH) ||
                event.at().isAfter(clock.instant()) ||
                !times.add(event.at()) ||
                event.kind() == null ||
                !List.of("RESET", "ROLLOVER", "REPLACEMENT").contains(event.kind()) ||
                ("ROLLOVER".equals(event.kind()) &&
                    (event.rolloverWh() == null ||
                        !Double.isFinite(event.rolloverWh()) ||
                        event.rolloverWh() <= 0)) ||
                (!"ROLLOVER".equals(event.kind()) && event.rolloverWh() != null)
            ) {
                throw invalid(
                    "Counter events require unique recorded times and an explicit rollover modulus"
                );
            }
        }
    }

    private void validateTopology(
        EnergyMeterRequest request,
        List<EnergyMeterDefinition> current,
        EnergyMeterDefinition latest
    ) {
        Map<UUID, UUID> parents = new HashMap<>();
        for (EnergyMeterDefinition meter : current) {
            if (
                parents.containsKey(meter.physicalMeterId()) &&
                !java.util.Objects.equals(
                    parents.get(meter.physicalMeterId()),
                    meter.parentPhysicalMeterId()
                )
            ) {
                throw invalid(
                    "Physical meter topology is ambiguous; resolve conflicting metadata first"
                );
            }
            parents.put(meter.physicalMeterId(), meter.parentPhysicalMeterId());
        }
        if (
            request.parentPhysicalMeterId() != null &&
            !parents.containsKey(request.parentPhysicalMeterId())
        ) {
            throw invalid("The parent physical meter must be registered in this account");
        }
        long identities = current
            .stream()
            .filter(meter -> meter.physicalMeterId().equals(request.physicalMeterId()))
            .count();
        boolean sameCurrent =
            latest != null && latest.physicalMeterId().equals(request.physicalMeterId());
        if (
            identities > (sameCurrent ? 1 : 0) &&
            !java.util.Objects.equals(
                parents.get(request.physicalMeterId()),
                request.parentPhysicalMeterId()
            )
        ) {
            throw invalid("One physical meter cannot have conflicting upstream relationships");
        }
        parents.put(request.physicalMeterId(), request.parentPhysicalMeterId());
        for (UUID start : parents.keySet()) {
            Set<UUID> visited = new HashSet<>();
            UUID currentId = start;
            while (currentId != null) {
                if (!visited.add(currentId) || visited.size() > 32) throw invalid(
                    "Meter topology must be acyclic with at most32 levels"
                );
                currentId = parents.get(currentId);
            }
        }
    }

    private ApplicationFailure invalid(String explanation) {
        return DeviceFailure.ENERGY_METER_INVALID.because(explanation);
    }
}

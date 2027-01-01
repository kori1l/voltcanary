package com.voltcanary.device.business;

import static com.voltcanary.device.business.OperationalRepository.MAX_FACTS_PER_READ;
import static com.voltcanary.device.business.OperationalRepository.MAX_SCHEDULE_REVISIONS;

import com.voltcanary.common.business.OperatingSchedule;
import com.voltcanary.common.business.OperationalFact;
import com.voltcanary.common.security.ResourceAction;
import com.voltcanary.device.audit.AuditedAction;
import com.voltcanary.device.audit.DeviceAuditService;
import com.voltcanary.device.domain.DeviceFailure;
import com.voltcanary.device.security.AuthenticatedUser;
import com.voltcanary.device.service.BusinessResourceAuthorization;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class OperationalFacts {

    private static final int MAX_IMPORTED_FACTS = 100;
    private static final Duration MAX_INTERVAL = Duration.ofDays(31);

    public record DeviceOperations(
        UUID deviceId,
        List<OperationalFact> facts,
        List<OperatingSchedule> schedules
    ) {}

    private final OperationalRepository repository;
    private final BusinessResourceAuthorization access;
    private final DeviceAuditService audit;
    private final Clock clock;

    public List<OperationalFact> read(
        AuthenticatedUser actor,
        UUID account,
        UUID workspace,
        UUID device,
        Instant from,
        Instant to
    ) {
        requireInterval(from, to);
        access.device(actor, account, workspace, ResourceAction.OPERATIONAL_READ, device);
        var facts = repository.facts(
            access.account(actor, account, workspace, ResourceAction.OPERATIONAL_READ),
            Set.of(device),
            from,
            to
        );
        if (facts.size() > MAX_FACTS_PER_READ) {
            throw OperationalInputChecks.invalid();
        }
        return facts;
    }

    /** Facts and schedules of several devices, in the order of the request. */
    public List<DeviceOperations> read(
        AuthenticatedUser actor,
        UUID account,
        UUID workspace,
        List<UUID> devices,
        Instant from,
        Instant to
    ) {
        requireInterval(from, to);
        Set<UUID> distinct = Set.copyOf(devices);
        if (
            access
                .subset(actor, account, workspace, ResourceAction.OPERATIONAL_READ, distinct)
                .size() != devices.size()
        ) {
            throw DeviceFailure.OPERATIONAL_SCOPE_CHANGED.because("Operational scope changed");
        }
        UUID owner =
            account == null
                ? access.account(actor, null, workspace, ResourceAction.OPERATIONAL_READ)
                : account;
        var facts = repository.facts(owner, distinct, from, to);
        if (facts.size() > MAX_FACTS_PER_READ) {
            throw DeviceFailure.OPERATIONAL_SCOPE_TOO_LARGE.because(
                "Choose a narrower operational scope"
            );
        }
        var factsByDevice = facts
            .stream()
            .collect(Collectors.groupingBy(OperationalFact::deviceId));
        var schedulesByDevice = repository
            .schedules(owner, distinct)
            .stream()
            .collect(Collectors.groupingBy(OperatingSchedule::deviceId));
        return devices
            .stream()
            .map(device ->
                new DeviceOperations(
                    device,
                    factsByDevice.getOrDefault(device, List.of()),
                    schedulesByDevice.getOrDefault(device, List.of())
                )
            )
            .toList();
    }

    public List<OperatingSchedule> schedules(
        AuthenticatedUser actor,
        UUID account,
        UUID workspace,
        UUID device
    ) {
        access.device(actor, account, workspace, ResourceAction.OPERATIONAL_READ, device);
        return repository.schedules(
            access.account(actor, account, workspace, ResourceAction.OPERATIONAL_READ),
            Set.of(device)
        );
    }

    @Transactional
    public List<OperationalFact> importFacts(
        AuthenticatedUser actor,
        UUID account,
        UUID workspace,
        List<OperationalFact> facts,
        boolean reviewed
    ) {
        if (facts == null || facts.isEmpty() || facts.size() > MAX_IMPORTED_FACTS || !reviewed) {
            throw OperationalInputChecks.invalid();
        }
        return facts
            .stream()
            .map(fact -> save(actor, account, workspace, fact, true))
            .toList();
    }

    @Transactional
    public OperationalFact save(
        AuthenticatedUser actor,
        UUID account,
        UUID workspace,
        OperationalFact request,
        boolean reviewed
    ) {
        OperationalInputChecks.fact(request, reviewed, clock.instant());
        access.device(
            actor,
            account,
            workspace,
            ResourceAction.OPERATIONAL_WRITE,
            request.deviceId()
        );
        account = access.account(actor, account, workspace, ResourceAction.OPERATIONAL_WRITE);
        repository.lock(account);
        if (!repository.sourceOwned(request.deviceId(), request.sourceId())) {
            throw OperationalInputChecks.invalid();
        }
        OperationalFact previous = repository.bySource(
            account,
            request.sourceId(),
            request.sourceEventId()
        );
        if (previous != null && request.version() == 0) {
            if (stored(previous.eventId(), previous.version(), request).equals(previous)) {
                return previous;
            }
            throw DeviceFailure.SOURCE_EVENT_REUSED.because(
                "Source event already exists with different facts"
            );
        }
        if (
            request.version() != (previous == null ? 0 : previous.version()) ||
            (previous != null && !previous.deviceId().equals(request.deviceId())) ||
            (previous != null &&
                request.eventId() != null &&
                !previous.eventId().equals(request.eventId()))
        ) {
            throw DeviceFailure.OPERATIONAL_FACT_CHANGED.because(
                "Operational fact revision changed"
            );
        }
        OperationalFact saved = stored(
            previous == null ? UUID.randomUUID() : previous.eventId(),
            request.version() + 1,
            request
        );
        repository.append(account, actor.id(), saved);
        audit.record(
            actor,
            account,
            previous == null
                ? AuditedAction.OPERATIONAL_FACT_CREATED
                : AuditedAction.OPERATIONAL_FACT_CORRECTED,
            saved.eventId()
        );
        return saved;
    }

    @Transactional
    public OperatingSchedule schedule(
        AuthenticatedUser actor,
        UUID account,
        UUID workspace,
        OperatingSchedule request,
        boolean reviewed
    ) {
        OperationalInputChecks.schedule(request, reviewed);
        access.device(
            actor,
            account,
            workspace,
            ResourceAction.OPERATIONAL_WRITE,
            request.deviceId()
        );
        account = access.account(actor, account, workspace, ResourceAction.OPERATIONAL_WRITE);
        repository.lock(account);
        var history = repository.schedules(account, Set.of(request.deviceId()));
        if (history.size() >= MAX_SCHEDULE_REVISIONS) {
            throw OperationalInputChecks.invalid();
        }
        UUID id = request.scheduleId() == null ? UUID.randomUUID() : request.scheduleId();
        int latest = history
            .stream()
            .filter(s -> s.scheduleId().equals(id))
            .mapToInt(OperatingSchedule::version)
            .max()
            .orElse(0);
        if (latest != request.version()) {
            throw DeviceFailure.OPERATING_SCHEDULE_CHANGED.because("Schedule revision changed");
        }
        if (
            history
                .stream()
                .anyMatch(
                    s ->
                        !s.scheduleId().equals(id) &&
                        request.effectiveFrom().isBefore(s.effectiveTo()) &&
                        s.effectiveFrom().isBefore(request.effectiveTo())
                )
        ) {
            throw OperationalInputChecks.invalid();
        }
        OperatingSchedule saved = new OperatingSchedule(
            id,
            latest + 1,
            request.deviceId(),
            request.timezone(),
            request.effectiveFrom(),
            request.effectiveTo(),
            List.copyOf(request.weekSlots()),
            List.copyOf(request.holidays()),
            request.reason()
        );
        repository.append(account, actor.id(), saved);
        audit.record(actor, account, AuditedAction.OPERATING_SCHEDULE_REVISION, id);
        return saved;
    }

    private static OperationalFact stored(UUID eventId, int version, OperationalFact request) {
        return new OperationalFact(
            eventId,
            version,
            request.deviceId(),
            request.sourceId(),
            request.sourceEventId(),
            request.kind(),
            request.completeness(),
            request.startAt(),
            request.endAt(),
            request.reason(),
            request.evidence()
        );
    }

    private void requireInterval(Instant from, Instant to) {
        if (
            from == null ||
            to == null ||
            !from.isBefore(to) ||
            Duration.between(from, to).compareTo(MAX_INTERVAL) > 0
        ) {
            throw OperationalInputChecks.invalid();
        }
    }
}

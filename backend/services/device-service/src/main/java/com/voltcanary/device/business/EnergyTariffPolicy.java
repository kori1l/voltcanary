package com.voltcanary.device.business;

import com.voltcanary.common.business.EnergyTariff;
import com.voltcanary.common.business.failure.ApplicationFailure;
import com.voltcanary.common.security.ResourceAction;
import com.voltcanary.device.audit.AuditedAction;
import com.voltcanary.device.audit.DeviceAuditService;
import com.voltcanary.device.domain.DeviceFailure;
import com.voltcanary.device.security.AuthenticatedUser;
import com.voltcanary.device.service.BusinessResourceAuthorization;
import java.time.DateTimeException;
import java.time.ZoneId;
import java.util.Comparator;
import java.util.Currency;
import java.util.HashMap;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class EnergyTariffPolicy {

    private final EnergyTariffRepository tariffs;
    private final BusinessResourceAuthorization access;
    private final DeviceAuditService audit;

    public List<EnergyTariff> list(AuthenticatedUser actor, UUID accountId, UUID workspaceId) {
        UUID account = access.account(actor, accountId, workspaceId, ResourceAction.TARIFF_READ);
        return tariffs.list(account, workspaceId);
    }

    @Transactional
    public EnergyTariff save(AuthenticatedUser actor, EnergyTariff request, boolean reviewed) {
        if (
            request == null ||
            !reviewed ||
            request.ratePerKWh() == null ||
            request.ratePerKWh().signum() < 0 ||
            request.ratePerKWh().precision() > 18 ||
            request.ratePerKWh().scale() > 8 ||
            request.version() < 0 ||
            request.effectiveFrom() == null ||
            request.effectiveTo() == null ||
            !request.effectiveFrom().isBefore(request.effectiveTo()) ||
            request.reason() == null ||
            request.reason().isBlank() ||
            request.reason().length() > 500
        ) {
            throw invalid();
        }
        try {
            Currency.getInstance(request.currency());
            ZoneId.of(request.timezone());
        } catch (IllegalArgumentException | NullPointerException | DateTimeException invalidCode) {
            throw invalid();
        }
        UUID account = access.account(
            actor,
            request.accountId(),
            request.workspaceId(),
            ResourceAction.TARIFF_WRITE
        );
        tariffs.lock(account);
        var history = tariffs.list(account, request.workspaceId());
        UUID id = request.tariffId() == null ? UUID.randomUUID() : request.tariffId();
        var previous = history
            .stream()
            .filter(t -> t.tariffId().equals(id))
            .max(Comparator.comparingInt(EnergyTariff::version))
            .orElse(null);
        if (
            request.version() != (previous == null ? 0 : previous.version()) ||
            (previous != null && previous.archived())
        ) {
            throw DeviceFailure.ENERGY_TARIFF_CHANGED.because(
                "Tariff revision changed or archived"
            );
        }
        if (history.size() >= 1000) {
            throw invalid();
        }
        var current = new HashMap<UUID, EnergyTariff>();
        history.forEach(t -> current.put(t.tariffId(), t));
        for (var tariff : current.values()) {
            if (
                !tariff.tariffId().equals(id) &&
                !tariff.archived() &&
                request.effectiveFrom().isBefore(tariff.effectiveTo()) &&
                tariff.effectiveFrom().isBefore(request.effectiveTo())
            ) {
                throw invalid();
            }
        }
        EnergyTariff saved = new EnergyTariff(
            id,
            request.version() + 1,
            account,
            request.workspaceId(),
            request.currency(),
            request.timezone(),
            request.ratePerKWh(),
            request.effectiveFrom(),
            request.effectiveTo(),
            request.taxesIncluded(),
            request.reason(),
            false
        );
        tariffs.append(saved, actor.id());
        audit.record(actor, account, AuditedAction.TARIFF_REVISION, id);
        return saved;
    }

    @Transactional
    public void archive(AuthenticatedUser actor, UUID account, UUID workspace, UUID id) {
        account = access.account(actor, account, workspace, ResourceAction.TARIFF_WRITE);
        tariffs.lock(account);
        if (
            tariffs
                .list(account, workspace)
                .stream()
                .noneMatch(t -> t.tariffId().equals(id))
        ) {
            throw DeviceFailure.ENERGY_TARIFF_NOT_FOUND.because("Tariff unavailable");
        }
        tariffs.archive(id, actor.id());
        audit.record(actor, account, AuditedAction.TARIFF_ARCHIVED, id);
    }

    private ApplicationFailure invalid() {
        return DeviceFailure.ENERGY_TARIFF_INVALID.because(
            "Review a valid non-overlapping flat tariff interval, decimal rate, currency and timezone"
        );
    }
}

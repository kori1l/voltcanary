package com.voltcanary.alert.service;

import com.voltcanary.alert.access.AlertAccessService;
import com.voltcanary.alert.domain.Alert;
import com.voltcanary.alert.domain.AlertFailure;
import com.voltcanary.alert.domain.AlertReadLimits;
import com.voltcanary.alert.dto.AlertListFilters;
import com.voltcanary.alert.dto.AlertPageResponse;
import com.voltcanary.alert.dto.AlertResponse;
import com.voltcanary.alert.dto.AlertSummaryResponse;
import com.voltcanary.common.business.failure.ApplicationFailure;
import com.voltcanary.common.events.analytics.AnomalyDetectedEvent;
import com.voltcanary.common.events.analytics.RiskScoreChangedEvent;
import com.voltcanary.common.security.ResourceAction;
import com.voltcanary.common.security.UserRole;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Network authorization precedes short local read/write transactions. */
@Service
@RequiredArgsConstructor
@Transactional(propagation = Propagation.NEVER)
public class AlertService {

    private final AlertAccessService access;
    private final DeviceHistoryDeletion deletions;
    private final AlertCreationWrites creation;
    private final AlertLifecycleWrites lifecycle;
    private final AlertReadQueries reads;

    public Alert handleAnomaly(AnomalyDetectedEvent event) {
        if (!deletions.writable(event.deviceId())) {
            return null;
        }
        UUID account = access.resolveDeviceAccountId(
            event.deviceId(),
            "anomaly:" + event.eventId()
        );
        return createOrReadExisting(() -> creation.handleAnomaly(event, account));
    }

    public Alert handleRiskScoreChanged(RiskScoreChangedEvent event) {
        if (!deletions.writable(event.deviceId())) {
            return null;
        }
        UUID account = access.resolveDeviceAccountId(
            event.deviceId(),
            "risk-score:" + event.eventId()
        );
        return createOrReadExisting(() -> creation.handleRiskScoreChanged(event, account));
    }

    /**
     * The unique deduplication key decides between parallel events on every replica. The second
     * attempt runs in a new transaction and finds the alert of the winner.
     */
    private static Alert createOrReadExisting(Supplier<Alert> attempt) {
        try {
            return attempt.get();
        } catch (DataIntegrityViolationException lostRace) {
            return attempt.get();
        }
    }

    public List<AlertResponse> listAlerts(
        String userId,
        UserRole role,
        String correlationId,
        AlertListFilters filters
    ) {
        return reads.list(access.accountScope(userId), normalized(filters));
    }

    public AlertSummaryResponse alertSummary(
        String userId,
        UserRole role,
        String correlationId,
        AlertListFilters filters
    ) {
        return reads.summary(access.accountScope(userId), normalized(filters));
    }

    public AlertPageResponse pageAlerts(
        String userId,
        UserRole role,
        String correlationId,
        AlertListFilters filters,
        Integer page,
        Integer size
    ) {
        return reads.page(
            access.accountScope(userId),
            normalized(filters),
            normalizedPage(page),
            normalizedSize(size)
        );
    }

    public AlertPageResponse supportSearchAlerts(
        String userId,
        UserRole role,
        AlertListFilters filters,
        UUID accountId,
        Integer page,
        Integer size
    ) {
        access.requirePrivileged(userId, role);
        UUID own = access.ownAccount(userId);
        if (accountId != null && !own.equals(accountId)) {
            throw new ApplicationFailure(
                AlertFailure.FOREIGN_ACCOUNT_REQUESTED,
                "Explicit resource scope required"
            );
        }
        return reads.page(own, normalized(filters), normalizedPage(page), normalizedSize(size));
    }

    public AlertResponse getAlert(UUID id, String userId, UserRole role, String correlationId) {
        return AlertViews.response(authorized(id, userId, role, correlationId));
    }

    public AlertResponse acknowledge(UUID id, String userId, UserRole role, String correlationId) {
        authorized(id, userId, role, correlationId);
        return lifecycle.acknowledge(id, parseUserId(userId), correlationId);
    }

    public AlertResponse resolve(
        UUID id,
        String reason,
        String userId,
        UserRole role,
        String correlationId
    ) {
        authorized(id, userId, role, correlationId);
        return lifecycle.resolve(id, reason, parseUserId(userId), correlationId);
    }

    public AlertResponse workspaceAcknowledge(
        UUID id,
        String authorization,
        UUID workspace,
        String userId,
        String correlationId
    ) {
        var alert = reads.snapshot(id);
        var actor = parseUserId(userId);
        access.workspaceAction(
            authorization,
            workspace,
            alert.getAccountId(),
            actor,
            alert.getDeviceId(),
            ResourceAction.INCIDENT_ACK
        );
        return lifecycle.acknowledge(id, actor, correlationId);
    }

    public AlertResponse workspaceResolve(
        UUID id,
        String reason,
        String authorization,
        UUID workspace,
        String userId,
        String correlationId
    ) {
        var alert = reads.snapshot(id);
        var actor = parseUserId(userId);
        access.workspaceAction(
            authorization,
            workspace,
            alert.getAccountId(),
            actor,
            alert.getDeviceId(),
            ResourceAction.INCIDENT_RESOLVE
        );
        return lifecycle.resolve(id, reason, actor, correlationId);
    }

    private Alert authorized(UUID id, String userId, UserRole role, String correlationId) {
        var alert = reads.snapshot(id);
        access.requireReadAccess(alert.getDeviceId(), userId, role, correlationId);
        return alert;
    }

    private AlertListFilters normalized(AlertListFilters filters) {
        return filters == null
            ? new AlertListFilters(null, null, null, null, null, null, null, null)
            : filters;
    }

    private int normalizedPage(Integer page) {
        return page == null
            ? AlertReadLimits.FIRST_PAGE
            : Math.max(AlertReadLimits.FIRST_PAGE, page);
    }

    private int normalizedSize(Integer size) {
        if (size == null) {
            return AlertReadLimits.DEFAULT_PAGE_SIZE;
        }
        return Math.max(
            AlertReadLimits.MIN_RESULT_COUNT,
            Math.min(size, AlertReadLimits.MAX_PAGE_SIZE)
        );
    }

    private UUID parseUserId(String userId) {
        if (userId == null || userId.isBlank()) {
            return null;
        }
        try {
            return UUID.fromString(userId);
        } catch (IllegalArgumentException exception) {
            return null;
        }
    }
}

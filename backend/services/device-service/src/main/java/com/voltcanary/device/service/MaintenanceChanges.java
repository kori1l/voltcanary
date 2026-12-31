package com.voltcanary.device.service;

import com.voltcanary.common.events.device.MaintenanceWindowEventType;
import com.voltcanary.device.audit.AuditedAction;
import com.voltcanary.device.audit.DeviceAuditService;
import com.voltcanary.device.domain.MaintenanceOperation;
import com.voltcanary.device.domain.MaintenanceWindow;
import com.voltcanary.device.event.MaintenanceWindowEventPublisher;
import com.voltcanary.device.security.AuthenticatedUser;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/** Audits the changes of maintenance and announces those of windows. */
@Service
@RequiredArgsConstructor
public class MaintenanceChanges {

    private final DeviceAuditService audit;
    private final MaintenanceWindowEventPublisher events;

    void operation(AuthenticatedUser user, AuditedAction action, MaintenanceOperation operation) {
        audit.record(user, operation.getAccountId(), action, operation.getId());
    }

    void created(AuthenticatedUser user, MaintenanceWindow window) {
        window(
            user,
            AuditedAction.MAINTENANCE_WINDOW_CREATED,
            MaintenanceWindowEventType.MAINTENANCE_WINDOW_CREATED,
            window
        );
    }

    void updated(AuthenticatedUser user, MaintenanceWindow window) {
        window(
            user,
            AuditedAction.MAINTENANCE_WINDOW_UPDATED,
            MaintenanceWindowEventType.MAINTENANCE_WINDOW_UPDATED,
            window
        );
    }

    void cancelled(AuthenticatedUser user, MaintenanceWindow window) {
        window(
            user,
            AuditedAction.MAINTENANCE_WINDOW_CANCELLED,
            MaintenanceWindowEventType.MAINTENANCE_WINDOW_CANCELLED,
            window
        );
    }

    void finished(AuthenticatedUser user, MaintenanceWindow window) {
        window(
            user,
            AuditedAction.MAINTENANCE_WINDOW_FINISHED_NOW,
            MaintenanceWindowEventType.MAINTENANCE_WINDOW_FINISHED,
            window
        );
    }

    private void window(
        AuthenticatedUser user,
        AuditedAction action,
        MaintenanceWindowEventType event,
        MaintenanceWindow window
    ) {
        audit.record(user, window.getAccountId(), action, window.getId());
        events.publish(event, window, user.id());
    }
}

package com.voltcanary.device.audit;

import com.voltcanary.device.security.AuthenticatedUser;
import java.util.UUID;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

@Service
@Slf4j
@lombok.RequiredArgsConstructor
public class DeviceAuditService {

    private final com.voltcanary.common.web.OrganizationAudit audit;

    public void change(
        AuthenticatedUser user,
        UUID account,
        UUID target,
        com.voltcanary.common.web.OrganizationAudit.Action action,
        com.voltcanary.common.web.OrganizationAudit.Snapshot before,
        com.voltcanary.common.web.OrganizationAudit.Snapshot after
    ) {
        audit.record(user.workspaceId(), account, user.id(), target, action, before, after);
    }

    private static final String CORRELATION_ID_HEADER = "X-Correlation-Id";

    public void record(
        AuthenticatedUser user,
        UUID accountId,
        AuditedAction action,
        UUID targetId
    ) {
        log.info(
            "deviceAudit action={} targetType={} targetId={} userId={} accountId={} correlationId={}",
            action,
            action.getTarget(),
            targetId,
            user == null ? null : user.id(),
            accountId,
            correlationId()
        );
    }

    private String correlationId() {
        if (
            !(RequestContextHolder.getRequestAttributes() instanceof
                ServletRequestAttributes attributes)
        ) {
            return null;
        }
        return attributes.getRequest().getHeader(CORRELATION_ID_HEADER);
    }
}

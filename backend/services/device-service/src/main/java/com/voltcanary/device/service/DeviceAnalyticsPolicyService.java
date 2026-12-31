package com.voltcanary.device.service;

import com.voltcanary.device.audit.AuditedAction;
import com.voltcanary.device.audit.DeviceAuditService;
import com.voltcanary.device.domain.Device;
import com.voltcanary.device.domain.DeviceAnalyticsConfig;
import com.voltcanary.device.dto.DeviceAnalyticsConfigRequest;
import com.voltcanary.device.dto.DeviceAnalyticsConfigResponse;
import com.voltcanary.device.event.DeviceRegistryEventPublisher;
import com.voltcanary.device.event.RegistryAction;
import com.voltcanary.device.event.RegistryResource;
import com.voltcanary.device.repository.DeviceAnalyticsConfigRepository;
import com.voltcanary.device.security.AuthenticatedUser;
import java.time.Clock;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class DeviceAnalyticsPolicyService {

    private enum PolicyState {
        ENABLED,
        DISABLED,
    }

    private final OwnedDevices ownedDevices;
    private final DeviceAnalyticsConfigRepository repository;
    private final DeviceAnalyticsPolicyMapper mapper;
    private final DeviceRegistryEventPublisher eventPublisher;
    private final DeviceAuditService auditService;
    private final Clock clock;

    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public DeviceAnalyticsConfigResponse get(AuthenticatedUser user, UUID deviceId) {
        Device device = ownedDevices.find(user, deviceId);
        return repository
            .findByDeviceId(device.getId())
            .map(mapper::toResponse)
            .orElseGet(() -> mapper.defaults(device.getId()));
    }

    @Transactional
    public DeviceAnalyticsConfigResponse update(
        AuthenticatedUser user,
        UUID deviceId,
        DeviceAnalyticsConfigRequest request
    ) {
        Device device = ownedDevices.find(user, deviceId);
        Map<String, Object> config = request.config() == null ? Map.of() : request.config();
        DeviceAnalyticsConfig entity = repository.findByDeviceId(device.getId()).orElseGet(() -> {
            DeviceAnalyticsConfig created = new DeviceAnalyticsConfig();
            created.setId(UUID.randomUUID());
            created.setDeviceId(device.getId());
            return created;
        });
        entity.setEnabled(request.enabled());
        entity.setConfigJson(mapper.toJson(config));
        entity.setUpdatedAt(clock.instant());
        DeviceAnalyticsConfig saved = repository.save(entity);
        auditService.record(
            user,
            device.getAccountId(),
            AuditedAction.ANALYTICS_CONFIG_UPDATED,
            saved.getId()
        );
        eventPublisher.publish(
            RegistryResource.ANALYTICS_CONFIG,
            RegistryAction.UPDATED,
            device.getAccountId(),
            device.getId(),
            saved.getId(),
            (saved.isEnabled() ? PolicyState.ENABLED : PolicyState.DISABLED).name()
        );
        return mapper.toResponse(saved);
    }
}

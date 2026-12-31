package com.voltcanary.device.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.device.audit.AuditedAction;
import com.voltcanary.device.audit.DeviceAuditService;
import com.voltcanary.device.domain.Device;
import com.voltcanary.device.domain.Sensor;
import com.voltcanary.device.dto.SensorRequest;
import com.voltcanary.device.dto.SensorResponse;
import com.voltcanary.device.event.DeviceRegistryEventPublisher;
import com.voltcanary.device.event.RegistryAction;
import com.voltcanary.device.event.RegistryResource;
import com.voltcanary.device.exception.NotFoundException;
import com.voltcanary.device.i18n.DeviceMessages;
import com.voltcanary.device.repository.SensorRepository;
import com.voltcanary.device.security.AuthenticatedUser;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Slf4j
public class SensorService {

    private final OwnedDevices ownedDevices;
    private final SensorRepository sensorRepository;
    private final ObjectMapper objectMapper;
    private final DeviceRegistryEventPublisher eventPublisher;
    private final DeviceAuditService auditService;
    private final Clock clock;

    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public List<SensorResponse> list(AuthenticatedUser user, UUID deviceId) {
        Device device = ownedDevices.find(user, deviceId);
        return sensorRepository
            .findByDeviceId(device.getId())
            .stream()
            .map(this::toResponse)
            .toList();
    }

    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public SensorResponse get(AuthenticatedUser user, UUID deviceId, UUID sensorId) {
        Device device = ownedDevices.find(user, deviceId);
        return toResponse(findOwnedSensor(device, sensorId));
    }

    @Transactional
    public SensorResponse create(AuthenticatedUser user, UUID deviceId, SensorRequest request) {
        Device device = ownedDevices.find(user, deviceId);
        Instant now = clock.instant();
        Sensor sensor = new Sensor();
        sensor.setId(UUID.randomUUID());
        sensor.setDeviceId(device.getId());
        apply(sensor, request);
        sensor.setCreatedAt(now);
        sensor.setUpdatedAt(now);
        Sensor saved = sensorRepository.save(sensor);
        auditService.record(
            user,
            device.getAccountId(),
            AuditedAction.SENSOR_CREATED,
            saved.getId()
        );
        eventPublisher.publish(
            RegistryResource.SENSOR,
            RegistryAction.CREATED,
            device.getAccountId(),
            device.getId(),
            saved.getId(),
            null
        );
        return toResponse(saved);
    }

    @Transactional
    public SensorResponse update(
        AuthenticatedUser user,
        UUID deviceId,
        UUID sensorId,
        SensorRequest request
    ) {
        Device device = ownedDevices.find(user, deviceId);
        Sensor sensor = findOwnedSensor(device, sensorId);
        apply(sensor, request);
        sensor.setUpdatedAt(clock.instant());
        Sensor saved = sensorRepository.save(sensor);
        auditService.record(
            user,
            device.getAccountId(),
            AuditedAction.SENSOR_UPDATED,
            saved.getId()
        );
        eventPublisher.publish(
            RegistryResource.SENSOR,
            RegistryAction.UPDATED,
            device.getAccountId(),
            device.getId(),
            saved.getId(),
            null
        );
        return toResponse(saved);
    }

    @Transactional
    public void delete(AuthenticatedUser user, UUID deviceId, UUID sensorId) {
        Device device = ownedDevices.find(user, deviceId);
        Sensor sensor = findOwnedSensor(device, sensorId);
        sensorRepository.delete(sensor);
        auditService.record(
            user,
            device.getAccountId(),
            AuditedAction.SENSOR_DELETED,
            sensor.getId()
        );
        eventPublisher.publish(
            RegistryResource.SENSOR,
            RegistryAction.DELETED,
            device.getAccountId(),
            device.getId(),
            sensor.getId(),
            null
        );
    }

    private void apply(Sensor sensor, SensorRequest request) {
        sensor.setName(request.name().trim());
        sensor.setType(request.type().trim());
        sensor.setUnit(trimToNull(request.unit()));
        sensor.setMetricMapping(trimToNull(request.metricMapping()));
        sensor.setMetadataJson(toJson(request.metadata() == null ? Map.of() : request.metadata()));
    }

    private Sensor findOwnedSensor(Device device, UUID sensorId) {
        return sensorRepository
            .findById(sensorId)
            .filter(sensor -> sensor.getDeviceId().equals(device.getId()))
            .orElseThrow(() -> new NotFoundException(DeviceMessages.SENSOR_NOT_FOUND));
    }

    private SensorResponse toResponse(Sensor sensor) {
        return new SensorResponse(
            sensor.getId(),
            sensor.getDeviceId(),
            sensor.getName(),
            sensor.getType(),
            sensor.getUnit(),
            sensor.getMetricMapping(),
            fromJson(sensor.getMetadataJson()),
            sensor.getCreatedAt(),
            sensor.getUpdatedAt()
        );
    }

    private String trimToNull(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return value.trim();
    }

    private String toJson(Map<String, Object> metadata) {
        try {
            return objectMapper.writeValueAsString(metadata);
        } catch (JsonProcessingException exception) {
            throw new IllegalArgumentException("Invalid sensor metadata");
        }
    }

    private Map<String, Object> fromJson(String json) {
        if (json == null || json.isBlank()) {
            return Map.of();
        }
        try {
            return objectMapper.readValue(json, new TypeReference<>() {});
        } catch (JsonProcessingException exception) {
            log.warn("storedSensorMetadataUnreadable");
            return Map.of();
        }
    }
}

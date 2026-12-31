package com.voltcanary.device.service;

import com.voltcanary.common.business.failure.ApplicationFailure;
import com.voltcanary.common.web.VehiclePositionTargets;
import com.voltcanary.device.config.InternalServiceAuth;
import com.voltcanary.device.domain.DeviceFailure;
import com.voltcanary.device.domain.DeviceType;
import com.voltcanary.device.i18n.DeviceMessages;
import com.voltcanary.device.repository.DataSourceRepository;
import com.voltcanary.device.repository.DeviceRepository;
import com.voltcanary.device.repository.DeviceTypeRepository;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;

@org.springframework.stereotype.Service
@RequiredArgsConstructor
public class PositionSourceReads {

    private static final int MAX_FLEET_TARGETS = 100;
    private static final int MAX_SOURCE_ID_CHARACTERS = 255;

    private final InternalServiceAuth auth;
    private final DataSourceRepository sources;
    private final DeviceRepository devices;
    private final DeviceTypeRepository types;

    public Map<String, String> source(String token, UUID deviceId, String sourceId) {
        auth.require(token);
        var device = devices.findById(deviceId).orElseThrow(() -> missing());
        var source = sources
            .findByDeviceId(deviceId)
            .stream()
            .filter(item -> sourceId.equals(item.getSourceId()))
            .findFirst()
            .orElseThrow(() -> missing());
        var type = types.findById(device.getDeviceTypeId()).orElseThrow(() -> missing());
        return Map.of(
            "deviceId",
            deviceId.toString(),
            "dataSourceId",
            source.getId().toString(),
            "sourceId",
            source.getSourceId(),
            "deviceType",
            type.getCode(),
            "sourceType",
            source.getSourceType().name(),
            "protocol",
            source.getProtocol().name()
        );
    }

    private ApplicationFailure missing() {
        return DeviceFailure.DEVICE_SOURCE_NOT_FOUND.because("Device source not found");
    }

    public Map<String, Boolean> fleet(String token, VehiclePositionTargets request) {
        auth.require(token);
        if (
            request.userId() == null ||
            request.targets() == null ||
            request.targets().isEmpty() ||
            request.targets().size() > MAX_FLEET_TARGETS
        ) {
            throw DeviceFailure.FLEET_REQUEST_INVALID.because(
                DeviceMessages.FLEET_REQUIRES_A_USER_AND_1_100_TARGETS.text()
            );
        }
        Set<UUID> requested = request
            .targets()
            .stream()
            .filter(PositionSourceReads::complete)
            .map(VehiclePositionTargets.Target::deviceId)
            .collect(Collectors.toSet());
        Map<UUID, String> ownedTypes = devices
            .findOwnedByUser(requested, request.userId())
            .stream()
            .collect(
                Collectors.toMap(
                    DeviceRepository.TypedDevice::getId,
                    DeviceRepository.TypedDevice::getTypeCode
                )
            );
        Set<VehiclePositionTargets.Target> bound = sources
            .findNamesByDeviceIds(ownedTypes.keySet())
            .stream()
            .map(source ->
                new VehiclePositionTargets.Target(source.getDeviceId(), source.getSourceId())
            )
            .collect(Collectors.toSet());
        for (VehiclePositionTargets.Target target : request.targets()) {
            if (!complete(target) || !ownedTypes.containsKey(target.deviceId())) {
                throw DeviceFailure.DEVICE_ACCESS_DENIED.because("Vehicle access denied");
            }
            if (!bound.contains(target)) {
                throw missing();
            }
            if (!DeviceType.VEHICLE_CODE.equals(ownedTypes.get(target.deviceId()))) {
                throw DeviceFailure.FLEET_REQUEST_INVALID.because("Fleet targets must be vehicles");
            }
        }
        return Map.of("allowed", true);
    }

    private static boolean complete(VehiclePositionTargets.Target target) {
        return (
            target != null &&
            target.deviceId() != null &&
            target.sourceId() != null &&
            !target.sourceId().isBlank() &&
            target.sourceId().length() <= MAX_SOURCE_ID_CHARACTERS
        );
    }
}

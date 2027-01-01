package com.voltcanary.device.service;

import com.voltcanary.common.business.failure.ApplicationFailure;
import com.voltcanary.common.web.VehiclePositionTargets;
import com.voltcanary.device.config.InternalServiceAuth;
import com.voltcanary.device.domain.DataSource;
import com.voltcanary.device.domain.Device;
import com.voltcanary.device.domain.DeviceFailure;
import com.voltcanary.device.domain.DeviceType;
import com.voltcanary.device.dto.PositionSources;
import com.voltcanary.device.i18n.DeviceMessages;
import com.voltcanary.device.repository.DataSourceRepository;
import com.voltcanary.device.repository.DeviceRepository;
import com.voltcanary.device.repository.DeviceTypeRepository;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class PositionSourceReads {

    private static final int MAX_FLEET_TARGETS = 100;
    private static final int MAX_SOURCE_TARGETS = 100;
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
        return describe(source, type);
    }

    /** Answers every target like the read of one source; a target that is not found is left out. */
    public List<PositionSources.Found> sources(String token, PositionSources.Request request) {
        auth.require(token);
        requireBounded(request);
        Set<UUID> ids = request
            .targets()
            .stream()
            .map(PositionSources.Target::deviceId)
            .collect(Collectors.toSet());
        List<Device> found = devices.findAllById(ids);
        Map<UUID, DeviceType> typesById = types
            .findAllById(found.stream().map(Device::getDeviceTypeId).collect(Collectors.toSet()))
            .stream()
            .collect(Collectors.toMap(DeviceType::getId, Function.identity()));
        Map<UUID, DeviceType> typeOfDevice = new HashMap<>();
        for (Device device : found) {
            var type = typesById.get(device.getDeviceTypeId());
            if (type != null) {
                typeOfDevice.put(device.getId(), type);
            }
        }
        Map<PositionSources.Target, DataSource> bound = sources
            .findByDeviceIdIn(List.copyOf(typeOfDevice.keySet()))
            .stream()
            .collect(
                Collectors.toMap(
                    source ->
                        new PositionSources.Target(source.getDeviceId(), source.getSourceId()),
                    Function.identity(),
                    (first, second) -> first
                )
            );
        return request
            .targets()
            .stream()
            .distinct()
            .filter(bound::containsKey)
            .map(target ->
                new PositionSources.Found(
                    target.deviceId(),
                    describe(bound.get(target), typeOfDevice.get(target.deviceId()))
                )
            )
            .toList();
    }

    private static void requireBounded(PositionSources.Request request) {
        if (
            request.targets() == null ||
            request.targets().isEmpty() ||
            request.targets().size() > MAX_SOURCE_TARGETS ||
            request
                .targets()
                .stream()
                .anyMatch(
                    target ->
                        target == null || target.deviceId() == null || target.sourceId() == null
                )
        ) {
            throw DeviceFailure.POSITION_SOURCE_TARGETS_INVALID.because(
                "Ask for 1 to " + MAX_SOURCE_TARGETS + " targets with a device and a source"
            );
        }
    }

    private static Map<String, String> describe(DataSource source, DeviceType type) {
        return Map.of(
            "deviceId",
            source.getDeviceId().toString(),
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

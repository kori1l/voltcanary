package com.voltcanary.device.service;

import com.voltcanary.common.business.source.ConnectorProfile;
import com.voltcanary.common.business.source.SourceStatus;
import com.voltcanary.common.events.device.DataSourceType;
import com.voltcanary.common.web.OrganizationAudit.Snapshot;
import com.voltcanary.device.domain.DataSource;
import com.voltcanary.device.domain.Device;
import com.voltcanary.device.domain.DeviceFailure;
import com.voltcanary.device.domain.InvalidRequestException;
import com.voltcanary.device.dto.DataSourceRequest;
import com.voltcanary.device.dto.DataSourceResponse;
import com.voltcanary.device.exception.NotFoundException;
import com.voltcanary.device.i18n.DeviceMessages;
import com.voltcanary.device.repository.DataSourceRepository;
import com.voltcanary.device.repository.DeviceRepository;
import com.voltcanary.device.security.AuthenticatedUser;
import com.voltcanary.device.telemetry.SourceRuntimeMappings;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.convert.DurationStyle;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class DataSourceService {

    private static final int MAX_IDENTIFIER_CHARACTERS = 128;
    private static final int MAX_REQUEST_KEY_CHARACTERS = 200;

    private final OwnedDevices owned;
    private final DeviceRepository deviceRepository;
    private final DataSourceRepository sources;
    private final SourceConnections connections;
    private final SourceChanges changes;
    private final SourceRuntimeMappings runtimeMappings;
    private final Clock clock;

    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public List<DataSourceResponse> list(AuthenticatedUser user, UUID deviceId) {
        Device device = owned.find(user, deviceId);
        return sources.findByDeviceId(device.getId()).stream().map(this::toResponse).toList();
    }

    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public DataSourceResponse get(AuthenticatedUser user, UUID deviceId, UUID dataSourceId) {
        Device device = owned.find(user, deviceId);
        return toResponse(findOwnedDataSource(device, dataSourceId));
    }

    @Transactional
    public DataSourceResponse create(
        AuthenticatedUser user,
        UUID deviceId,
        DataSourceRequest request
    ) {
        return create(user, deviceId, request, null);
    }

    /** The key fixes the source ID, so a repeated request returns the source it already created. */
    @Transactional
    public DataSourceResponse create(
        AuthenticatedUser user,
        UUID deviceId,
        DataSourceRequest request,
        String key
    ) {
        Device device = owned.lock(user, deviceId);
        UUID id = key == null ? UUID.randomUUID() : requestedId(user, device, key);
        var replay = sources.findById(id);
        if (replay.isPresent()) {
            return replayed(replay.get(), device, request);
        }

        connections.requireNew(device, request, null);
        Instant now = clock.instant();
        Snapshot previous = null;
        DataSource dataSource = new DataSource();
        dataSource.setId(id);
        dataSource.setDeviceId(device.getId());
        String sourceId = normalizeRequired(request.externalId(), "externalId");
        dataSource.setName(sourceId);
        dataSource.setType(request.sourceType());
        dataSource.setSourceId(sourceId);
        if (request.sourceType() != DataSourceType.SIMULATOR) {
            deviceRepository.preserveHistory(device.getId());
        }
        dataSource.setSourceType(request.sourceType());
        dataSource.setProtocol(request.protocol());
        dataSource.setConnectionRef(null);
        applyRuntimeConfig(dataSource, request);
        dataSource.setCreatedAt(now);
        dataSource.advanceRuntimeVersion(now);

        DataSource saved = sources.save(dataSource);
        changes.recorded(user, device, previous, saved, SourceChange.CREATED);
        return toResponse(saved);
    }

    private static UUID requestedId(AuthenticatedUser user, Device device, String key) {
        if (key.isBlank() || key.length() > MAX_REQUEST_KEY_CHARACTERS) {
            throw new InvalidRequestException(DeviceMessages.IDEMPOTENCY_KEY_INVALID);
        }
        String identity = String.join(
            ":",
            "data-source",
            user.id().toString(),
            device.getId().toString(),
            key
        );
        return UUID.nameUUIDFromBytes(identity.getBytes(StandardCharsets.UTF_8));
    }

    private DataSourceResponse replayed(
        DataSource source,
        Device device,
        DataSourceRequest request
    ) {
        if (
            !source.getDeviceId().equals(device.getId()) ||
            source.getProtocol() != request.protocol() ||
            !source.getSourceId().equals(request.externalId())
        ) {
            throw DeviceFailure.IDEMPOTENCY_KEY_REUSED.because("Idempotency key payload conflict");
        }
        return toResponse(source);
    }

    @Transactional
    public DataSourceResponse update(
        AuthenticatedUser user,
        UUID deviceId,
        UUID dataSourceId,
        DataSourceRequest request
    ) {
        return update(user, deviceId, dataSourceId, request, null);
    }

    /** With an expected version, a source that changed since the caller read it is not overwritten. */
    @Transactional
    public DataSourceResponse update(
        AuthenticatedUser user,
        UUID deviceId,
        UUID dataSourceId,
        DataSourceRequest request,
        Long expectedConfigVersion
    ) {
        Device device = owned.lock(user, deviceId);
        DataSource dataSource = lockOwnedDataSource(device, dataSourceId);
        if (
            expectedConfigVersion != null &&
            expectedConfigVersion != dataSource.runtimeConfigVersion()
        ) {
            throw DeviceFailure.STALE_CONNECTOR_PROFILE.withCodeAsMessage();
        }
        Snapshot previous = SourceChanges.snapshot(device, dataSource);
        connections.requireNew(device, request, dataSource);
        dataSource.setType(request.sourceType());
        if (request.sourceType() != DataSourceType.SIMULATOR) {
            deviceRepository.preserveHistory(device.getId());
        }
        dataSource.setSourceType(request.sourceType());
        dataSource.setProtocol(request.protocol());
        applyRuntimeConfig(dataSource, request);
        String sourceId = normalizeRequired(request.externalId(), "externalId");
        dataSource.setName(sourceId);
        dataSource.setSourceId(sourceId);
        dataSource.advanceRuntimeVersion(clock.instant());
        DataSource saved = sources.save(dataSource);
        changes.recorded(user, device, previous, saved, SourceChange.UPDATED);
        return toResponse(saved);
    }

    @Transactional
    public void disable(AuthenticatedUser user, UUID deviceId, UUID dataSourceId) {
        Device device = owned.lock(user, deviceId);
        DataSource dataSource = lockOwnedDataSource(device, dataSourceId);
        Snapshot previous = SourceChanges.snapshot(device, dataSource);
        Instant now = clock.instant();
        dataSource.setEnabled(false);
        dataSource.setStatus(SourceStatus.DISABLED);
        if (dataSource.getTokenRevokedAt() == null) {
            dataSource.setTokenRevokedAt(now);
        }
        dataSource.advanceRuntimeVersion(now);
        DataSource saved = sources.save(dataSource);
        changes.recorded(user, device, previous, saved, SourceChange.DISABLED);
    }

    private DataSource lockOwnedDataSource(Device device, UUID dataSourceId) {
        return sources
            .findByIdAndDeviceId(dataSourceId, device.getId())
            .orElseThrow(() -> new NotFoundException(DeviceMessages.DATA_SOURCE_NOT_FOUND));
    }

    private DataSource findOwnedDataSource(Device device, UUID dataSourceId) {
        return sources
            .findById(dataSourceId)
            .filter(source -> source.getDeviceId().equals(device.getId()))
            .orElseThrow(() -> new NotFoundException(DeviceMessages.DATA_SOURCE_NOT_FOUND));
    }

    private DataSourceResponse toResponse(DataSource dataSource) {
        return new DataSourceResponse(
            dataSource.getId(),
            dataSource.getDeviceId(),
            dataSource.getSourceType().name(),
            dataSource.getProtocol().name(),
            dataSource.getSourceId(),
            runtimeMappings.objectMap(dataSource.getMappingJson()),
            runtimeMappings.objectMap(dataSource.getAdapterConfigJson()),
            runtimeMappings.stringMap(dataSource.getCredentialReferencesJson()),
            dataSource.getHomeRegion(),
            dataSource.runtimeConfigVersion(),
            dataSource.getStatus()
        );
    }

    static String normalizeRequired(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new InvalidRequestException(DeviceMessages.FIELD_REQUIRED, field);
        }
        String normalized = value.trim();
        if (normalized.length() > MAX_IDENTIFIER_CHARACTERS) {
            throw new InvalidRequestException(
                DeviceMessages.FIELD_TOO_LONG,
                field,
                MAX_IDENTIFIER_CHARACTERS
            );
        }
        if (!normalized.matches("^[A-Za-z0-9._:-]+$")) {
            throw new InvalidRequestException(DeviceMessages.FIELD_CHARACTERS_UNSUPPORTED, field);
        }
        return normalized;
    }

    private void applyRuntimeConfig(DataSource source, DataSourceRequest request) {
        var profile = new ConnectorProfile(
            request.adapterConfig(),
            request.mapping(),
            request.credentialReferences(),
            DurationStyle::detectAndParse
        );
        ConnectorProfile.Readiness readiness;
        try {
            readiness = switch (request.protocol()) {
                case MQTT -> profile.mqtt();
                case HTTP_POLLING -> profile.http();
                case OPC_UA -> profile.opcUa();
                case MODBUS_TCP -> profile.modbus();
                default -> ConnectorProfile.Readiness.CONFIGURED;
            };
        } catch (IllegalArgumentException invalid) {
            // A parser can include the supplied endpoint or header in its exception.
            throw DeviceFailure.INVALID_CONNECTOR_PROFILE.withCodeAsMessage();
        }
        boolean ready = readiness == ConnectorProfile.Readiness.CONFIGURED;
        if (!ready && source.getStatus() != null && source.getStatus() != SourceStatus.DISABLED) {
            throw DeviceFailure.INCOMPLETE_CONNECTOR_PROFILE.withCodeAsMessage();
        }
        runtimeMappings.apply(source, request);
        // enabled records owner intent. Explicit disable clears it and cannot be undone by editing.
        if (source.getStatus() == null) {
            source.setEnabled(true);
        }
        if (
            source.getStatus() == null ||
            (source.getStatus() == SourceStatus.DISABLED && source.isEnabled())
        ) {
            source.setStatus(ready ? SourceStatus.ACTIVE : SourceStatus.DISABLED);
        }
    }
}

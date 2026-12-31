package com.voltcanary.device.service;

import com.voltcanary.common.business.source.ConnectorProfile;
import com.voltcanary.common.business.source.SourceStatus;
import com.voltcanary.common.business.source.SourceTokenPolicy;
import com.voltcanary.common.events.device.DeviceStatus;
import com.voltcanary.common.events.identity.AccountStatus;
import com.voltcanary.device.audit.DeviceAuditService;
import com.voltcanary.device.domain.DataSource;
import com.voltcanary.common.events.device.DataSourceProtocol;
import com.voltcanary.common.events.device.DataSourceType;
import com.voltcanary.device.domain.Device;
import com.voltcanary.device.domain.DeviceFailure;
import com.voltcanary.device.dto.DataSourceImportResponse;
import com.voltcanary.device.dto.DataSourceRequest;
import com.voltcanary.device.dto.DataSourceResponse;
import com.voltcanary.device.dto.InternalDataSourceResponse;
import com.voltcanary.device.dto.SourceTokenResponse;
import com.voltcanary.device.dto.SourceConnectionMatch;
import com.voltcanary.device.event.DeviceRegistryEventPublisher;
import com.voltcanary.device.event.SourceRuntimeConfigEventPublisher;
import com.voltcanary.device.exception.NotFoundException;
import com.voltcanary.device.exception.AccountInactiveException;
import com.voltcanary.device.repository.AccountRepository;
import com.voltcanary.device.repository.DataSourceRepository;
import com.voltcanary.device.repository.DeviceRepository;
import com.voltcanary.device.security.AuthenticatedUser;
import com.voltcanary.device.telemetry.SourceRuntimeMappings;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import com.voltcanary.common.web.OrganizationAudit.Action;
import com.voltcanary.common.web.OrganizationAudit.Snapshot;
import java.util.UUID;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class DataSourceService {

    private static final int IMPORT_COLUMN_COUNT = 3;
    private static final int EXTERNAL_ID_COLUMN = 0;
    private static final int SOURCE_TYPE_COLUMN = 1;
    private static final int PROTOCOL_COLUMN = 2;
    private static final int FIRST_DATA_ROW = 1;
    private static final int MAX_IDENTIFIER_CHARACTERS = 128;
    private static final int MAX_REQUEST_KEY_CHARACTERS = 200;

    private final DeviceService deviceService;
    private final AccountRepository accountRepository;
    private final DeviceRepository deviceRepository;
    private final DataSourceRepository dataSourceRepository;
    private final DeviceRegistryEventPublisher eventPublisher;
    private final SourceRuntimeConfigEventPublisher runtimeConfigEventPublisher;
    private final DeviceAuditService auditService;
    private final SourceRuntimeMappings runtimeMappings;
    private final Clock clock;
    private final SecureRandom secureRandom = new SecureRandom();

    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public List<DataSourceResponse> list(AuthenticatedUser user, UUID deviceId) {
        Device device = deviceService.findOwned(user, deviceId);
        return dataSourceRepository
            .findByDeviceId(device.getId())
            .stream()
            .map(this::toResponse)
            .toList();
    }

    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public DataSourceResponse get(AuthenticatedUser user, UUID deviceId, UUID dataSourceId) {
        Device device = deviceService.findOwned(user, deviceId);
        return toResponse(findOwnedDataSource(device, dataSourceId));
    }

    @Transactional(readOnly = true)
    public List<SourceConnectionMatch> findConnections(
        AuthenticatedUser user, DataSourceProtocol protocol, Map<String, Object> adapterConfig
    ) {
        var account = accountRepository.findByUserId(user.id()).orElseThrow(() ->
            DeviceFailure.ACCOUNT_SETUP_REQUIRED.withCodeAsMessage()
        );
        if (account.getStatus() != AccountStatus.ACTIVE) {
            throw new AccountInactiveException("Active account required");
        }
        return ConnectorTarget.from(protocol, adapterConfig)
            .map(target -> connectionMatches(account.getId(), target))
            .orElseGet(List::of);
    }

    private List<SourceConnectionMatch> connectionMatches(UUID accountId, ConnectorTarget target) {
        return dataSourceRepository
            .connectionCandidates(accountId, target.protocol(), DeviceStatus.DECOMMISSIONED)
            .stream()
            .filter(candidate -> ConnectorTarget.from(
                target.protocol(), runtimeMappings.objectMap(candidate.getAdapterConfig())
            ).filter(target::equals).isPresent())
            .map(candidate -> new SourceConnectionMatch(
                candidate.getDeviceId(), candidate.getDeviceName(), candidate.getDataSourceId(), target.kind()
            ))
            .toList();
    }

    /** Source writes already hold the account lock through lockSourceOwner. */
    private void checkNewConnection(Device device, DataSourceRequest request, DataSource previous) {
        var target = ConnectorTarget.from(request.protocol(), request.adapterConfig())
            .filter(value -> value.kind() == SourceConnectionMatch.Kind.SAME_TARGET);
        if (target.isEmpty()) return;
        if (previous != null && target.equals(ConnectorTarget.from(
            previous.getProtocol(), runtimeMappings.objectMap(previous.getAdapterConfigJson())
        ))) return;
        UUID previousId = previous == null ? null : previous.getId();
        if (connectionMatches(device.getAccountId(), target.get()).stream()
            .anyMatch(match -> !Objects.equals(previousId, match.dataSourceId()))) {
            throw DeviceFailure.SOURCE_CONNECTION_ALREADY_BOUND.withCodeAsMessage();
        }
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
        Device device = deviceService.lockSourceOwner(user, deviceId);
        UUID id = key == null ? UUID.randomUUID() : requestedId(user, device, key);
        var replay = dataSourceRepository.findById(id);
        if (replay.isPresent()) return replayed(replay.get(), device, request);

        checkNewConnection(device, request, null);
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

        DataSource saved = dataSourceRepository.save(dataSource);
        auditService.change(user, device.getAccountId(), saved.getId(), Action.SOURCE_CHANGED, previous,
            new Snapshot(device.getId(), saved.getStatus() == SourceStatus.ACTIVE, null, null, null));
        auditService.record(
            user,
            device.getAccountId(),
            "DATA_SOURCE_CREATED",
            "DATA_SOURCE",
            saved.getId()
        );
        eventPublisher.publish(
            "DATA_SOURCE",
            "CREATED",
            device.getAccountId(),
            device.getId(),
            saved.getId(),
            saved.getStatus().name()
        );
        runtimeConfigEventPublisher.publish(device.getAccountId(), saved);
        return toResponse(saved);
    }

    private static UUID requestedId(AuthenticatedUser user, Device device, String key) {
        if (key.isBlank() || key.length() > MAX_REQUEST_KEY_CHARACTERS) {
            throw new IllegalArgumentException("Idempotency-Key is invalid");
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
    public DataSourceImportResponse importCsv(AuthenticatedUser user, UUID deviceId, String csv) {
        Device device = deviceService.lockSourceOwner(user, deviceId);
        List<String> errors = new ArrayList<>();
        List<DataSourceRequest> requests = new ArrayList<>();
        Set<String> importedSourceIds = new HashSet<>();
        Set<String> existingSourceIds = dataSourceRepository
            .findByDeviceId(device.getId())
            .stream()
            .map(DataSource::getSourceId)
            .collect(Collectors.toSet());

        List<String[]> rows;
        try {
            rows = RegistryCsv.read(csv);
        } catch (IllegalArgumentException invalid) {
            return new DataSourceImportResponse(0, List.of(invalid.getMessage()));
        }
        if (
            rows.isEmpty() ||
            rows.getFirst().length != IMPORT_COLUMN_COUNT ||
            !"externalId".equalsIgnoreCase(rows.getFirst()[EXTERNAL_ID_COLUMN].trim()) ||
            !"sourceType".equalsIgnoreCase(rows.getFirst()[SOURCE_TYPE_COLUMN].trim()) ||
            !"protocol".equalsIgnoreCase(rows.getFirst()[PROTOCOL_COLUMN].trim())
        ) {
            errors.add("Header must be externalId,sourceType,protocol");
        }
        for (int index = FIRST_DATA_ROW; index < rows.size(); index++) {
            String[] columns = rows.get(index);
            try {
                DataSourceRequest request = validateImportRow(
                    columns,
                    index + 1,
                    existingSourceIds,
                    importedSourceIds
                );
                requests.add(request);
            } catch (IllegalArgumentException exception) {
                errors.add(exception.getMessage());
            }
        }

        if (!errors.isEmpty()) {
            return new DataSourceImportResponse(0, errors);
        }

        requests.forEach(request -> create(user, device.getId(), request));
        return new DataSourceImportResponse(requests.size(), List.of());
    }

    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public String exportCsv(AuthenticatedUser user, UUID deviceId) {
        Device device = deviceService.findOwned(user, deviceId);
        StringBuilder csv = new StringBuilder(
            "id,deviceId,externalId,sourceType,protocol,status\n"
        );
        dataSourceRepository
            .findByDeviceId(device.getId())
            .forEach(source ->
                csv
                    .append(source.getId())
                    .append(',')
                    .append(source.getDeviceId())
                    .append(',')
                    .append(RegistryCsv.cell(source.getSourceId()))
                    .append(',')
                    .append(source.getSourceType())
                    .append(',')
                    .append(source.getProtocol())
                    .append(',')
                    .append(source.getStatus())
                    .append('\n')
            );
        return csv.toString();
    }

    @Transactional
    public SourceTokenResponse rotateToken(
        AuthenticatedUser user,
        UUID deviceId,
        UUID dataSourceId
    ) {
        Device device = deviceService.lockSourceOwner(user, deviceId);
        DataSource dataSource = lockOwnedDataSource(device, dataSourceId);
        Snapshot previous = new Snapshot(device.getId(), dataSource.getStatus() == SourceStatus.ACTIVE, null, null, null);
        if (device.getStatus() != DeviceStatus.ACTIVE) {
            throw DeviceFailure.ACTIVE_DEVICE_REQUIRED.because(
                "Active device is required to issue a source token"
            );
        }

        String token = generateToken();
        String prefix = token.substring(
            0,
            Math.min(SourceTokenPolicy.LOOKUP_PREFIX_CHARACTERS, token.length())
        );
        dataSource.setIngestionTokenHash(sha256Hex(token));
        dataSource.setTokenPrefix(prefix);
        dataSource.setCredentialsRef(prefix);
        dataSource.setTokenCreatedAt(clock.instant());
        dataSource.setTokenRevokedAt(null);
        if (dataSource.getStatus() == SourceStatus.REVOKED && dataSource.isEnabled()) {
            dataSource.setStatus(SourceStatus.ACTIVE);
        }
        dataSource.advanceRuntimeVersion(clock.instant());
        DataSource saved = dataSourceRepository.save(dataSource);
        auditService.change(user, device.getAccountId(), saved.getId(), Action.SOURCE_CHANGED, previous,
            new Snapshot(device.getId(), saved.getStatus() == SourceStatus.ACTIVE, null, null, null));
        auditService.record(
            user,
            device.getAccountId(),
            "DATA_SOURCE_TOKEN_ROTATED",
            "DATA_SOURCE",
            saved.getId()
        );
        eventPublisher.publish(
            "DATA_SOURCE",
            "TOKEN_ROTATED",
            device.getAccountId(),
            device.getId(),
            saved.getId(),
            saved.getStatus().name()
        );
        runtimeConfigEventPublisher.publish(device.getAccountId(), saved);
        return new SourceTokenResponse(token, prefix);
    }

    @Transactional
    public void revokeToken(AuthenticatedUser user, UUID deviceId, UUID dataSourceId) {
        Device device = deviceService.lockSourceOwner(user, deviceId);
        DataSource dataSource = lockOwnedDataSource(device, dataSourceId);
        Snapshot previous = new Snapshot(device.getId(), dataSource.getStatus() == SourceStatus.ACTIVE, null, null, null);
        dataSource.setTokenRevokedAt(clock.instant());
        if (dataSource.getStatus() != SourceStatus.DISABLED) dataSource.setStatus(SourceStatus.REVOKED);
        dataSource.advanceRuntimeVersion(clock.instant());
        DataSource saved = dataSourceRepository.save(dataSource);
        auditService.change(user, device.getAccountId(), saved.getId(), Action.SOURCE_CHANGED, previous,
            new Snapshot(device.getId(), saved.getStatus() == SourceStatus.ACTIVE, null, null, null));
        auditService.record(
            user,
            device.getAccountId(),
            "DATA_SOURCE_TOKEN_REVOKED",
            "DATA_SOURCE",
            saved.getId()
        );
        eventPublisher.publish(
            "DATA_SOURCE",
            "TOKEN_REVOKED",
            device.getAccountId(),
            device.getId(),
            saved.getId(),
            saved.getStatus().name()
        );
        runtimeConfigEventPublisher.publish(device.getAccountId(), saved);
    }

    @Transactional
    public void markTokenUsed(UUID dataSourceId) {
        DataSource dataSource = dataSourceRepository
            .lockById(dataSourceId)
            .orElseThrow(() -> new NotFoundException("Data source not found"));
        dataSource.setTokenLastUsedAt(clock.instant());
        dataSource.setLastSeenAt(clock.instant());
        dataSource.advanceRuntimeVersion(clock.instant());
        dataSourceRepository.save(dataSource);
    }

    @Transactional(readOnly = true)
    public boolean exists(UUID deviceId, String sourceId) {
        return dataSourceRepository.existsReporting(
            deviceId,
            sourceId,
            SourceStatus.ACTIVE,
            DeviceStatus.ACTIVE,
            AccountStatus.ACTIVE
        );
    }

    @Transactional
    public DataSourceResponse update(
        AuthenticatedUser user,
        UUID deviceId,
        UUID dataSourceId,
        DataSourceRequest request
    ) {
        Device device = deviceService.lockSourceOwner(user, deviceId);
        DataSource dataSource = lockOwnedDataSource(device, dataSourceId);
        Snapshot previous = new Snapshot(device.getId(), dataSource.getStatus() == SourceStatus.ACTIVE, null, null, null);
        checkNewConnection(device, request, dataSource);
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
        DataSource saved = dataSourceRepository.save(dataSource);
        auditService.change(user, device.getAccountId(), saved.getId(), Action.SOURCE_CHANGED, previous,
            new Snapshot(device.getId(), saved.getStatus() == SourceStatus.ACTIVE, null, null, null));
        auditService.record(
            user,
            device.getAccountId(),
            "DATA_SOURCE_UPDATED",
            "DATA_SOURCE",
            saved.getId()
        );
        eventPublisher.publish(
            "DATA_SOURCE",
            "UPDATED",
            device.getAccountId(),
            device.getId(),
            saved.getId(),
            saved.getStatus().name()
        );
        runtimeConfigEventPublisher.publish(device.getAccountId(), saved);
        return toResponse(saved);
    }

    @Transactional
    public void disable(AuthenticatedUser user, UUID deviceId, UUID dataSourceId) {
        Device device = deviceService.lockSourceOwner(user, deviceId);
        DataSource dataSource = lockOwnedDataSource(device, dataSourceId);
        Snapshot previous = new Snapshot(device.getId(), dataSource.getStatus() == SourceStatus.ACTIVE, null, null, null);
        Instant now = clock.instant();
        dataSource.setEnabled(false);
        dataSource.setStatus(SourceStatus.DISABLED);
        if (dataSource.getTokenRevokedAt() == null) {
            dataSource.setTokenRevokedAt(now);
        }
        dataSource.advanceRuntimeVersion(now);
        DataSource saved = dataSourceRepository.save(dataSource);
        auditService.change(user, device.getAccountId(), saved.getId(), Action.SOURCE_CHANGED, previous,
            new Snapshot(device.getId(), saved.getStatus() == SourceStatus.ACTIVE, null, null, null));
        auditService.record(
            user,
            device.getAccountId(),
            "DATA_SOURCE_DISABLED",
            "DATA_SOURCE",
            saved.getId()
        );
        eventPublisher.publish(
            "DATA_SOURCE",
            "DISABLED",
            device.getAccountId(),
            device.getId(),
            saved.getId(),
            saved.getStatus().name()
        );
        runtimeConfigEventPublisher.publish(device.getAccountId(), saved);
    }

    @Transactional(readOnly = true)
    public InternalDataSourceResponse findInternalByTokenPrefix(String tokenPrefix) {
        return toInternalResponse(
            dataSourceRepository
                .findByTokenPrefix(tokenPrefix)
                .orElseThrow(() -> new NotFoundException("Data source not found"))
        );
    }

    @Transactional(readOnly = true)
    public InternalDataSourceResponse findInternalByExternalId(String externalId) {
        return toInternalResponse(
            dataSourceRepository
                .findFirstBySourceId(externalId)
                .orElseThrow(() -> new NotFoundException("Data source not found"))
        );
    }

    @Transactional(readOnly = true)
    public InternalDataSourceResponse findInternal(UUID dataSourceId) {
        return toInternalResponse(
            dataSourceRepository
                .findById(dataSourceId)
                .orElseThrow(() -> new NotFoundException("Data source not found"))
        );
    }

    private DataSource lockOwnedDataSource(Device device, UUID dataSourceId) {
        return dataSourceRepository
            .findByIdAndDeviceId(dataSourceId, device.getId())
            .orElseThrow(() -> new NotFoundException("Data source not found"));
    }

    private DataSource findOwnedDataSource(Device device, UUID dataSourceId) {
        return dataSourceRepository
            .findById(dataSourceId)
            .filter(source -> source.getDeviceId().equals(device.getId()))
            .orElseThrow(() -> new NotFoundException("Data source not found"));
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

    private InternalDataSourceResponse toInternalResponse(DataSource dataSource) {
        Device device = deviceRepository
            .findById(dataSource.getDeviceId())
            .orElseThrow(() -> new NotFoundException("Device not found"));
        return new InternalDataSourceResponse(
            device.getAccountId(),
            dataSource.getDeviceId(),
            dataSource.getId(),
            dataSource.getSourceId(),
            dataSource.getSourceType().name(),
            dataSource.getProtocol().name(),
            dataSource.runtimeStatus(
                accountRepository
                    .findById(device.getAccountId())
                    .map(com.voltcanary.device.domain.Account::getStatus)
                    .orElse(null),
                device.getStatus()
            ),
            dataSource.getTokenPrefix(),
            dataSource.getIngestionTokenHash(),
            runtimeConfigEventPublisher.processingMapping(dataSource),
            dataSource.runtimeConfigVersion()
        );
    }

    private String generateToken() {
        byte[] bytes = new byte[SourceTokenPolicy.ENTROPY_BYTES];
        secureRandom.nextBytes(bytes);
        return (
            SourceTokenPolicy.TOKEN_PREFIX +
            Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
        );
    }

    private String sha256Hex(String value) {
        try {
            byte[] digest = MessageDigest.getInstance(SourceTokenPolicy.DIGEST_ALGORITHM).digest(
                value.getBytes(StandardCharsets.UTF_8)
            );
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("Failed to hash source token", exception);
        }
    }

    private String normalizeRequired(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(field + " is required");
        }
        String normalized = value.trim();
        if (normalized.length() > MAX_IDENTIFIER_CHARACTERS) {
            throw new IllegalArgumentException(field + " must be at most 128 characters");
        }
        if (!normalized.matches("^[A-Za-z0-9._:-]+$")) {
            throw new IllegalArgumentException(field + " contains unsupported characters");
        }
        return normalized;
    }

    private DataSourceRequest validateImportRow(
        String[] columns,
        int rowNumber,
        Set<String> existingSourceIds,
        Set<String> importedSourceIds
    ) {
        if (columns.length != IMPORT_COLUMN_COUNT) {
            throw new IllegalArgumentException("Row " + rowNumber + ": expected 3 columns");
        }
        String externalId = normalizeRequired(columns[EXTERNAL_ID_COLUMN], "externalId");
        if (existingSourceIds.contains(externalId) || !importedSourceIds.add(externalId)) {
            throw new IllegalArgumentException(
                "Row " + rowNumber + ": duplicate externalId " + externalId
            );
        }
        try {
            return new DataSourceRequest(
                DataSourceType.valueOf(columns[SOURCE_TYPE_COLUMN].trim()),
                DataSourceProtocol.valueOf(columns[PROTOCOL_COLUMN].trim()),
                externalId
            );
        } catch (IllegalArgumentException exception) {
            throw new IllegalArgumentException(
                "Row " + rowNumber + ": unknown source type or protocol"
            );
        }
    }

    private void applyRuntimeConfig(DataSource source, DataSourceRequest request) {
        var profile = new ConnectorProfile(request.adapterConfig(), request.mapping(),
            request.credentialReferences(), org.springframework.boot.convert.DurationStyle::detectAndParse);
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
        if (source.getStatus() == null) source.setEnabled(true);
        if (source.getStatus() == null || (source.getStatus() == SourceStatus.DISABLED && source.isEnabled())) {
            source.setStatus(ready ? SourceStatus.ACTIVE : SourceStatus.DISABLED);
        }
    }
}

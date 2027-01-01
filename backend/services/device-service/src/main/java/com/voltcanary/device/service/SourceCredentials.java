package com.voltcanary.device.service;

import com.voltcanary.common.business.source.SourceStatus;
import com.voltcanary.common.business.source.SourceTokenPolicy;
import com.voltcanary.common.events.device.DeviceStatus;
import com.voltcanary.common.web.OrganizationAudit.Snapshot;
import com.voltcanary.device.domain.DataSource;
import com.voltcanary.device.domain.Device;
import com.voltcanary.device.domain.DeviceFailure;
import com.voltcanary.device.dto.SourceTokenResponse;
import com.voltcanary.device.exception.NotFoundException;
import com.voltcanary.device.i18n.DeviceMessages;
import com.voltcanary.device.repository.DataSourceRepository;
import com.voltcanary.device.security.AuthenticatedUser;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.util.Base64;
import java.util.HexFormat;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Issues, revokes and tracks the ingestion token of a source. */
@Service
@RequiredArgsConstructor
public class SourceCredentials {

    private final OwnedDevices owned;
    private final DataSourceRepository sources;
    private final SourceChanges changes;
    private final Clock clock;
    private final SecureRandom secureRandom = new SecureRandom();

    @Transactional
    public SourceTokenResponse rotateToken(
        AuthenticatedUser user,
        UUID deviceId,
        UUID dataSourceId
    ) {
        Device device = owned.lock(user, deviceId);
        DataSource dataSource = lockOwnedDataSource(device, dataSourceId);
        Snapshot previous = SourceChanges.snapshot(device, dataSource);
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
        DataSource saved = sources.save(dataSource);
        changes.recorded(user, device, previous, saved, SourceChange.TOKEN_ROTATED);
        return new SourceTokenResponse(token, prefix);
    }

    @Transactional
    public void revokeToken(AuthenticatedUser user, UUID deviceId, UUID dataSourceId) {
        Device device = owned.lock(user, deviceId);
        DataSource dataSource = lockOwnedDataSource(device, dataSourceId);
        Snapshot previous = SourceChanges.snapshot(device, dataSource);
        dataSource.setTokenRevokedAt(clock.instant());
        if (dataSource.getStatus() != SourceStatus.DISABLED) {
            dataSource.setStatus(SourceStatus.REVOKED);
        }
        dataSource.advanceRuntimeVersion(clock.instant());
        DataSource saved = sources.save(dataSource);
        changes.recorded(user, device, previous, saved, SourceChange.TOKEN_REVOKED);
    }

    @Transactional
    public void markTokenUsed(UUID dataSourceId) {
        DataSource dataSource = sources
            .lockById(dataSourceId)
            .orElseThrow(() -> new NotFoundException(DeviceMessages.DATA_SOURCE_NOT_FOUND));
        dataSource.setTokenLastUsedAt(clock.instant());
        dataSource.setLastSeenAt(clock.instant());
        dataSource.advanceRuntimeVersion(clock.instant());
        sources.save(dataSource);
    }

    private DataSource lockOwnedDataSource(Device device, UUID dataSourceId) {
        return sources
            .findByIdAndDeviceId(dataSourceId, device.getId())
            .orElseThrow(() -> new NotFoundException(DeviceMessages.DATA_SOURCE_NOT_FOUND));
    }

    private String generateToken() {
        byte[] bytes = new byte[SourceTokenPolicy.ENTROPY_BYTES];
        secureRandom.nextBytes(bytes);
        return (
            SourceTokenPolicy.TOKEN_PREFIX +
            Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
        );
    }

    private static String sha256Hex(String value) {
        try {
            byte[] digest = MessageDigest.getInstance(SourceTokenPolicy.DIGEST_ALGORITHM).digest(
                value.getBytes(StandardCharsets.UTF_8)
            );
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("Failed to hash source token", exception);
        }
    }
}

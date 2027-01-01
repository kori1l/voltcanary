package com.voltcanary.device.service;

import com.voltcanary.common.business.source.SourceStatus;
import com.voltcanary.common.events.device.DeviceStatus;
import com.voltcanary.common.events.identity.AccountStatus;
import com.voltcanary.device.domain.Account;
import com.voltcanary.device.domain.DataSource;
import com.voltcanary.device.domain.Device;
import com.voltcanary.device.dto.InternalDataSourceResponse;
import com.voltcanary.device.event.SourceRuntimeConfigEventPublisher;
import com.voltcanary.device.exception.NotFoundException;
import com.voltcanary.device.i18n.DeviceMessages;
import com.voltcanary.device.repository.AccountRepository;
import com.voltcanary.device.repository.DataSourceRepository;
import com.voltcanary.device.repository.DeviceRepository;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Answers other services about sources. Their controllers check the service token. */
@Service
@RequiredArgsConstructor
public class InternalSourceReads {

    private final DataSourceRepository sources;
    private final DeviceRepository devices;
    private final AccountRepository accounts;
    private final SourceRuntimeConfigEventPublisher runtimeEvents;

    @Transactional(readOnly = true)
    public boolean exists(UUID deviceId, String sourceId) {
        return sources.existsReporting(
            deviceId,
            sourceId,
            SourceStatus.ACTIVE,
            DeviceStatus.ACTIVE,
            AccountStatus.ACTIVE
        );
    }

    @Transactional(readOnly = true)
    public InternalDataSourceResponse findInternalByTokenPrefix(String tokenPrefix) {
        return toInternalResponse(
            sources
                .findByTokenPrefix(tokenPrefix)
                .orElseThrow(() -> new NotFoundException(DeviceMessages.DATA_SOURCE_NOT_FOUND))
        );
    }

    @Transactional(readOnly = true)
    public InternalDataSourceResponse findInternalByExternalId(String externalId) {
        return toInternalResponse(
            sources
                .findFirstBySourceId(externalId)
                .orElseThrow(() -> new NotFoundException(DeviceMessages.DATA_SOURCE_NOT_FOUND))
        );
    }

    @Transactional(readOnly = true)
    public InternalDataSourceResponse findInternal(UUID dataSourceId) {
        return toInternalResponse(
            sources
                .findById(dataSourceId)
                .orElseThrow(() -> new NotFoundException(DeviceMessages.DATA_SOURCE_NOT_FOUND))
        );
    }

    private InternalDataSourceResponse toInternalResponse(DataSource dataSource) {
        Device device = devices
            .findById(dataSource.getDeviceId())
            .orElseThrow(() -> new NotFoundException(DeviceMessages.DEVICE_NOT_FOUND));
        return new InternalDataSourceResponse(
            device.getAccountId(),
            dataSource.getDeviceId(),
            dataSource.getId(),
            dataSource.getSourceId(),
            dataSource.getSourceType().name(),
            dataSource.getProtocol().name(),
            dataSource.runtimeStatus(
                accounts.findById(device.getAccountId()).map(Account::getStatus).orElse(null),
                device.getStatus()
            ),
            dataSource.getTokenPrefix(),
            dataSource.getIngestionTokenHash(),
            runtimeEvents.processingMapping(dataSource),
            dataSource.runtimeConfigVersion()
        );
    }
}

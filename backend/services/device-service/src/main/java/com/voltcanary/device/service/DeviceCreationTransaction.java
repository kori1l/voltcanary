package com.voltcanary.device.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.voltcanary.common.events.device.DeviceStatus;
import com.voltcanary.device.domain.DeviceFailure;
import com.voltcanary.device.dto.DeviceRequest;
import com.voltcanary.device.dto.DeviceResponse;
import com.voltcanary.device.repository.AccountRowRepository;
import com.voltcanary.device.repository.DeviceCreationReceiptRepository;
import com.voltcanary.device.repository.DeviceCreationReceiptRepository.Key;
import com.voltcanary.device.repository.DeviceCreationReceiptRepository.Receipt;
import com.voltcanary.device.repository.DeviceRepository;
import com.voltcanary.device.security.AuthenticatedUser;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class DeviceCreationTransaction {

    private static final Duration CREATION_RECEIPT_RETENTION = Duration.ofDays(31);

    private final DeviceCreationReceiptRepository receipts;
    private final AccountRowRepository accountRows;
    private final DeviceRepository registry;
    private final DeviceService devices;
    private final DeviceReads reads;
    private final AccountService accounts;
    private final ObjectMapper mapper;
    private final Clock clock;

    @Transactional
    public DeviceResponse create(
        AuthenticatedUser actor,
        UUID accountId,
        DeviceRequest request,
        String key
    ) {
        accountRows.lock(accountId);
        if (!accounts.currentAccount(actor).getId().equals(accountId)) {
            throw DeviceFailure.ACCOUNT_SCOPE_CHANGED.because("Account scope changed");
        }
        var replay = lookup(actor, accountId, request, key);
        if (replay.isPresent()) {
            return replay.get();
        }
        DeviceResponse created = devices.create(actor, request);
        registry.flush();
        Instant now = clock.instant();
        // Keep the receipt if the resource is deleted: a lost response must never cause re-creation.
        receipts.insert(
            new Key(actor.id(), accountId, key),
            new Receipt(digest(request), created.id()),
            now,
            now.plus(CREATION_RECEIPT_RETENTION)
        );
        return created;
    }

    @Transactional(readOnly = true)
    public Optional<DeviceResponse> lookup(
        AuthenticatedUser actor,
        UUID accountId,
        DeviceRequest request,
        String key
    ) {
        return receipts
            .find(new Key(actor.id(), accountId, key))
            .map(receipt -> replayed(actor, request, receipt));
    }

    private DeviceResponse replayed(
        AuthenticatedUser actor,
        DeviceRequest request,
        Receipt receipt
    ) {
        if (!receipt.payloadDigest().equals(digest(request))) {
            throw DeviceFailure.IDEMPOTENCY_KEY_REUSED.because("Idempotency key payload conflict");
        }
        DeviceResponse existing = reads.get(actor, receipt.deviceId());
        if (existing.status() == DeviceStatus.DECOMMISSIONED) {
            throw DeviceFailure.CREATED_DEVICE_DECOMMISSIONED.because(
                "Created device was decommissioned; it will not be recreated"
            );
        }
        return existing;
    }

    @Scheduled(
        fixedDelayString = "${app.device.creation-receipt-cleanup-delay:3600000}",
        initialDelayString = "${app.device.creation-receipt-cleanup-delay:3600000}"
    )
    @Transactional
    public void purgeExpired() {
        receipts.deleteRetainedBefore(clock.instant());
    }

    private String digest(DeviceRequest request) {
        try {
            byte[] body = mapper
                .writer()
                .with(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS)
                .writeValueAsBytes(request);
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(body));
        } catch (JsonProcessingException | NoSuchAlgorithmException failure) {
            throw new IllegalArgumentException("Cannot encode device request", failure);
        }
    }
}

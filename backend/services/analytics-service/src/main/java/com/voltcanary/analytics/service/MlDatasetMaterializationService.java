package com.voltcanary.analytics.service;

import com.voltcanary.analytics.dto.MlInternalDatasetRequest;
import com.voltcanary.analytics.dto.MlInternalDatasetResponse;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class MlDatasetMaterializationService {

    private final MlDatasetValidationService validationService;
    private final MlDatasetPreviewCheck previewCheck;
    private final MlInternalDatasetRecords records;
    private final MlDatasetWrites writes;

    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public MlInternalDatasetResponse createFromInternalTelemetry(
        UUID accountId,
        UUID userId,
        MlInternalDatasetRequest request
    ) {
        validationService.validateCreateRequest(request);
        MlDatasetValidationResult validation = validationService.validateTelemetry(request);
        previewCheck.requireFresh(accountId, request, validation);

        return writes.commit(() ->
            records.save(
                accountId,
                userId,
                request,
                validation,
                previewCheck.qualityProfile(accountId, request, validation)
            )
        );
    }
}

package com.voltcanary.analytics.service;

import com.voltcanary.analytics.domain.AnalyticsFailure;
import com.voltcanary.analytics.dto.MlCsvSchemaMapping;
import com.voltcanary.analytics.dto.MlExternalImportResponse;
import com.voltcanary.analytics.service.MlExternalImportParser.ImportResult;
import com.voltcanary.common.business.failure.ApplicationFailure;
import java.io.IOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

@Service
@RequiredArgsConstructor
@Slf4j
public class MlExternalDatasetImportService {

    private static final long MAX_CSV_BYTES = 10 * 1024 * 1024;

    private final MlExternalImportParser parser;
    private final MlExternalDatasetRecords records;
    private final MlDatasetWrites writes;
    private final Clock clock;

    @Transactional(propagation = Propagation.NEVER)
    public MlExternalImportResponse importCsv(
        UUID accountId,
        UUID userId,
        String datasetName,
        String description,
        MultipartFile file,
        MlCsvSchemaMapping mapping
    ) {
        return importFile(accountId, userId, datasetName, description, file, mapping, false);
    }

    @Transactional(propagation = Propagation.NEVER)
    public MlExternalImportResponse importJsonl(
        UUID accountId,
        UUID userId,
        String datasetName,
        String description,
        MultipartFile file,
        MlCsvSchemaMapping mapping
    ) {
        return importFile(accountId, userId, datasetName, description, file, mapping, true);
    }

    private MlExternalImportResponse importFile(
        UUID accountId,
        UUID userId,
        String datasetName,
        String description,
        MultipartFile file,
        MlCsvSchemaMapping mapping,
        boolean jsonl
    ) {
        validateFile(file);
        MlImportSchema.validateMapping(mapping);
        byte[] content = readBytes(file);
        String contentHash = sha256(content);
        Instant now = clock.instant();
        var dataset = records.dataset(accountId, userId, datasetName, description, file, now);
        String mediaType = jsonl ? "application/x-ndjson" : "text/csv";
        var importedFile = records.importedFile(
            accountId,
            userId,
            dataset.getId(),
            file,
            content,
            contentHash,
            mapping,
            mediaType,
            now
        );
        Map<UUID, UUID> owners = new LinkedHashMap<>();
        ImportResult result = jsonl
            ? parser.parseJsonlRows(accountId, importedFile.getId(), content, mapping, now, owners)
            : parser.parseRows(accountId, importedFile.getId(), content, mapping, now, owners);
        if (Boolean.FALSE.equals(mapping.allowPartialAcceptance()) && result.rejectedRows() > 0) {
            throw new ApplicationFailure(
                AnalyticsFailure.IMPORT_ROWS_REJECTED,
                "Import contains rejected rows and partial acceptance is disabled"
            );
        }
        var response = writes.commit(() ->
            records.save(
                dataset,
                importedFile,
                mapping,
                result,
                jsonl ? "JSONL import" : "CSV import"
            )
        );
        log.info(
            "mlExternalImportCompleted importedFileId={} datasetId={} accountId={} mediaType={}" +
                " acceptedRows={} rejectedRows={}",
            importedFile.getId(),
            dataset.getId(),
            accountId,
            mediaType,
            response.acceptedRows(),
            response.rejectedRows()
        );
        return response;
    }

    private void validateFile(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new ApplicationFailure(
                AnalyticsFailure.IMPORT_FILE_INVALID,
                "CSV import file is required"
            );
        }
        if (file.getSize() > MAX_CSV_BYTES) {
            throw new ApplicationFailure(
                AnalyticsFailure.IMPORT_TOO_LARGE,
                "CSV import file exceeds 10 MiB"
            );
        }
    }

    private byte[] readBytes(MultipartFile file) {
        try {
            return file.getBytes();
        } catch (IOException exception) {
            throw new ApplicationFailure(
                AnalyticsFailure.IMPORT_FILE_INVALID,
                "Could not read CSV import file",
                exception
            );
        }
    }

    private String sha256(byte[] content) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(content);
            StringBuilder builder = new StringBuilder("sha256:");
            for (byte b : digest) {
                builder.append(String.format("%02x", b));
            }
            return builder.toString();
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is not available", exception);
        }
    }
}

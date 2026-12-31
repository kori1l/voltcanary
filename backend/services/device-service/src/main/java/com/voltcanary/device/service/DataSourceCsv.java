package com.voltcanary.device.service;

import com.voltcanary.common.events.device.DataSourceProtocol;
import com.voltcanary.common.events.device.DataSourceType;
import com.voltcanary.device.domain.DataSource;
import com.voltcanary.device.domain.Device;
import com.voltcanary.device.dto.DataSourceImportResponse;
import com.voltcanary.device.dto.DataSourceRequest;
import com.voltcanary.device.repository.DataSourceRepository;
import com.voltcanary.device.security.AuthenticatedUser;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Imports and exports the sources of one device as CSV. */
@Service
@RequiredArgsConstructor
public class DataSourceCsv {

    private static final int IMPORT_COLUMN_COUNT = 3;
    private static final int EXTERNAL_ID_COLUMN = 0;
    private static final int SOURCE_TYPE_COLUMN = 1;
    private static final int PROTOCOL_COLUMN = 2;
    private static final int FIRST_DATA_ROW = 1;

    private final DataSourceService service;
    private final OwnedDevices owned;
    private final DataSourceRepository sources;

    @Transactional
    public DataSourceImportResponse importCsv(AuthenticatedUser user, UUID deviceId, String csv) {
        Device device = owned.lock(user, deviceId);
        List<String> errors = new ArrayList<>();
        List<DataSourceRequest> requests = new ArrayList<>();
        Set<String> importedSourceIds = new HashSet<>();
        Set<String> existingSourceIds = sources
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

        requests.forEach(request -> service.create(user, device.getId(), request));
        return new DataSourceImportResponse(requests.size(), List.of());
    }

    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public String exportCsv(AuthenticatedUser user, UUID deviceId) {
        Device device = owned.find(user, deviceId);
        StringBuilder csv = new StringBuilder(
            "id,deviceId,externalId,sourceType,protocol,status\n"
        );
        sources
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

    private static DataSourceRequest validateImportRow(
        String[] columns,
        int rowNumber,
        Set<String> existingSourceIds,
        Set<String> importedSourceIds
    ) {
        if (columns.length != IMPORT_COLUMN_COUNT) {
            throw new IllegalArgumentException("Row " + rowNumber + ": expected 3 columns");
        }
        String externalId = DataSourceService.normalizeRequired(
            columns[EXTERNAL_ID_COLUMN],
            "externalId"
        );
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
}

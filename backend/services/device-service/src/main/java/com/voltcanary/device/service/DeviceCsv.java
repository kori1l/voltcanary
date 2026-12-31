package com.voltcanary.device.service;

import com.voltcanary.device.commercial.DeviceAdmission;
import com.voltcanary.device.domain.Account;
import com.voltcanary.device.domain.Device;
import com.voltcanary.device.dto.DeviceImportResponse;
import com.voltcanary.device.dto.DeviceRequest;
import com.voltcanary.device.dto.DeviceResponse;
import com.voltcanary.device.security.AuthenticatedUser;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Imports and exports the devices of an account as CSV. */
@Service
@RequiredArgsConstructor
public class DeviceCsv {

    private static final int CSV_HEADER_ROW = 0;
    private static final int CSV_NAME_COLUMN = 0;
    private static final int CSV_TYPE_COLUMN = 1;
    private static final int CSV_LOCATION_COLUMN = 2;
    private static final int CSV_MANUFACTURER_COLUMN = 3;
    private static final int CSV_MODEL_COLUMN = 4;
    private static final int REQUIRED_CSV_COLUMNS = 2;
    private static final int CSV_LINE_NUMBER_OFFSET = 1;
    private static final int MAX_DEVICE_TEXT_LENGTH = 255;

    private final DeviceService devices;
    private final DeviceReads reads;
    private final DeviceDescriptions descriptions;
    private final LocationService locations;
    private final AccountService accounts;
    private final DeviceAdmission admission;

    @Transactional
    public DeviceImportResponse importCsv(AuthenticatedUser user, String csv) {
        if (csv == null || csv.isBlank()) {
            return new DeviceImportResponse(0, List.of("CSV body is empty"));
        }
        List<DeviceRequest> requests = new ArrayList<>();
        List<String> errors = new ArrayList<>();
        List<String[]> rows;
        try {
            rows = RegistryCsv.read(csv);
        } catch (IllegalArgumentException invalid) {
            return new DeviceImportResponse(0, List.of(invalid.getMessage()));
        }
        for (int index = 0; index < rows.size(); index++) {
            String[] columns = rows.get(index);
            if (
                index == CSV_HEADER_ROW &&
                columns.length >= REQUIRED_CSV_COLUMNS &&
                "name".equalsIgnoreCase(columns[CSV_NAME_COLUMN].trim()) &&
                "type".equalsIgnoreCase(columns[CSV_TYPE_COLUMN].trim())
            ) {
                continue;
            }
            if (columns.length < REQUIRED_CSV_COLUMNS) {
                errors.add(
                    "line " + (index + CSV_LINE_NUMBER_OFFSET) + ": expected at least name,type"
                );
                continue;
            }
            UUID locationId = parseOptionalUuid(
                column(columns, CSV_LOCATION_COLUMN),
                index + CSV_LINE_NUMBER_OFFSET,
                errors
            );
            DeviceRequest request = new DeviceRequest(
                locationId,
                column(columns, CSV_NAME_COLUMN),
                column(columns, CSV_TYPE_COLUMN),
                column(columns, CSV_MANUFACTURER_COLUMN),
                column(columns, CSV_MODEL_COLUMN),
                Map.of()
            );
            validateImportRow(user, request, index + CSV_LINE_NUMBER_OFFSET, errors);
            requests.add(request);
        }
        if (!errors.isEmpty()) {
            return new DeviceImportResponse(0, errors);
        }
        if (!requests.isEmpty()) {
            Account account = accounts.currentAccount(user);
            var batch = admission.csv(account.getId(), user.id(), requests.size(), csv);
            if (batch != null) {
                requests.forEach(request -> devices.create(user, request, account, batch));
            }
        }
        return new DeviceImportResponse(requests.size(), List.of());
    }

    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public String exportCsv(AuthenticatedUser user) {
        StringBuilder csv = new StringBuilder(
            "id,name,type,locationId,manufacturer,model,status\n"
        );
        for (DeviceResponse device : reads.list(user)) {
            csv.append(device.id())
                .append(',')
                .append(RegistryCsv.cell(device.name()))
                .append(',')
                .append(RegistryCsv.cell(device.type()))
                .append(',')
                .append(device.locationId() == null ? "" : device.locationId())
                .append(',')
                .append(RegistryCsv.cell(device.manufacturer()))
                .append(',')
                .append(RegistryCsv.cell(device.model()))
                .append(',')
                .append(RegistryCsv.cell(device.status().name()))
                .append('\n');
        }
        return csv.toString();
    }

    private static String column(String[] columns, int index) {
        if (index >= columns.length) {
            return null;
        }
        String value = columns[index].trim();
        return value.isEmpty() ? null : value;
    }

    private static UUID parseOptionalUuid(String value, int line, List<String> errors) {
        if (value == null) {
            return null;
        }
        try {
            return UUID.fromString(value);
        } catch (IllegalArgumentException exception) {
            errors.add("line " + line + ": invalid locationId");
            return null;
        }
    }

    private void validateImportRow(
        AuthenticatedUser user,
        DeviceRequest request,
        int line,
        List<String> errors
    ) {
        try {
            descriptions.type(request.type());
            if (request.locationId() != null) {
                locations.findOwned(user, request.locationId());
            }
            DeviceService.normalizeRequired(request.name(), "name");
            if (
                request.name().length() > MAX_DEVICE_TEXT_LENGTH ||
                (request.manufacturer() != null &&
                    request.manufacturer().length() > MAX_DEVICE_TEXT_LENGTH) ||
                (request.model() != null && request.model().length() > MAX_DEVICE_TEXT_LENGTH)
            ) {
                throw new IllegalArgumentException(
                    "Device text fields must be at most " + MAX_DEVICE_TEXT_LENGTH + " characters"
                );
            }
        } catch (RuntimeException exception) {
            errors.add("line " + line + ": " + exception.getMessage());
        }
    }
}

package com.voltcanary.device.business;

import com.voltcanary.common.business.OperatingSchedule;
import com.voltcanary.common.business.OperationalFact;
import com.voltcanary.common.business.OperationalFactCompleteness;
import com.voltcanary.common.business.failure.ApplicationFailure;
import com.voltcanary.device.domain.DeviceFailure;
import java.time.DateTimeException;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.ZoneId;
import java.util.Objects;

/** Checks of operational input that need neither the account nor stored data. */
final class OperationalInputChecks {

    private static final String SOURCE_EVENT_ID = "[A-Za-z0-9_.:-]{1,160}";
    private static final int MAX_REASON_CHARACTERS = 500;
    private static final int MAX_WEEK_SLOTS = 28;
    private static final int MAX_HOLIDAYS = 366;
    private static final int FIRST_DAY_OF_WEEK = DayOfWeek.MONDAY.getValue();
    private static final int LAST_DAY_OF_WEEK = DayOfWeek.SUNDAY.getValue();

    private OperationalInputChecks() {}

    static void fact(OperationalFact request, boolean reviewed, Instant now) {
        if (
            request == null ||
            !reviewed ||
            request.deviceId() == null ||
            request.sourceId() == null ||
            request.sourceEventId() == null ||
            !request.sourceEventId().matches(SOURCE_EVENT_ID) ||
            request.version() < 0 ||
            request.kind() == null ||
            request.completeness() == null ||
            request.startAt() == null ||
            request.startAt().isAfter(now) ||
            (request.endAt() != null &&
                (!request.startAt().isBefore(request.endAt()) || request.endAt().isAfter(now))) ||
            (request.completeness() == OperationalFactCompleteness.COMPLETED &&
                request.endAt() == null) ||
            request.reason() == null ||
            request.reason().isBlank() ||
            request.reason().length() > MAX_REASON_CHARACTERS ||
            (request.evidence() != null &&
                !request.evidence().equals("/devices/" + request.deviceId()))
        ) {
            throw invalid();
        }
    }

    static void schedule(OperatingSchedule request, boolean reviewed) {
        if (
            request == null ||
            !reviewed ||
            request.deviceId() == null ||
            request.version() < 0 ||
            request.effectiveFrom() == null ||
            request.effectiveTo() == null ||
            !request.effectiveFrom().isBefore(request.effectiveTo()) ||
            request.weekSlots() == null ||
            request.weekSlots().size() > MAX_WEEK_SLOTS ||
            request.holidays() == null ||
            request.holidays().size() > MAX_HOLIDAYS ||
            request.holidays().stream().anyMatch(Objects::isNull) ||
            request.weekSlots().stream().anyMatch(Objects::isNull) ||
            request.reason() == null ||
            request.reason().isBlank() ||
            request.reason().length() > MAX_REASON_CHARACTERS
        ) {
            throw invalid();
        }
        timezone(request.timezone());
        weekSlots(request);
    }

    private static void timezone(String timezone) {
        try {
            ZoneId.of(timezone);
        } catch (DateTimeException | NullPointerException unknownZone) {
            throw invalid();
        }
    }

    private static void weekSlots(OperatingSchedule request) {
        for (var slot : request.weekSlots()) {
            if (
                slot == null ||
                slot.dayOfWeek() < FIRST_DAY_OF_WEEK ||
                slot.dayOfWeek() > LAST_DAY_OF_WEEK ||
                slot.from() == null ||
                slot.to() == null ||
                !slot.from().isBefore(slot.to())
            ) {
                throw invalid();
            }
            if (
                request
                    .weekSlots()
                    .stream()
                    .filter(
                        other ->
                            other.dayOfWeek() == slot.dayOfWeek() &&
                            slot.from().isBefore(other.to()) &&
                            other.from().isBefore(slot.to())
                    )
                    .count() != 1
            ) {
                throw invalid();
            }
        }
    }

    static ApplicationFailure invalid() {
        return DeviceFailure.OPERATIONAL_INPUT_INVALID.because(
            "Review valid confirmed operational facts, source identity and schedule boundaries"
        );
    }
}

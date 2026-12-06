package com.voltcanary.aiagent.domain;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;
import java.util.Arrays;

/** Closed model arguments of the operation protocol; unrelated catalogue identifiers remain extensible. */
public final class DashboardOperationValues {

    private DashboardOperationValues() {}

    public interface Value {
        String wireValue();
    }

    public enum Width implements Value {
        FULL,
        HALF,
        THIRD;

        @JsonValue
        public String wireValue() {
            return name();
        }

        @JsonCreator
        public static Width fromWire(String value) {
            return valueOf(value);
        }
    }

    public enum Position implements Value {
        TOP,
        BOTTOM,
        BEFORE,
        AFTER;

        @JsonValue
        public String wireValue() {
            return name();
        }

        @JsonCreator
        public static Position fromWire(String value) {
            return valueOf(value);
        }

        public boolean needsAnchor() {
            return this == BEFORE || this == AFTER;
        }

        public String compositionPosition() {
            return switch (this) {
                case TOP -> "START";
                case BOTTOM -> "END";
                case BEFORE, AFTER -> name();
            };
        }
    }

    public enum HistoryView implements Value {
        LINE("line"),
        LIST("list"),
        AREA("area"),
        BAR("bar"),
        HORIZONTAL_BAR("horizontal-bar");

        private final String wire;

        HistoryView(String wire) {
            this.wire = wire;
        }

        @JsonValue
        public String wireValue() {
            return wire;
        }

        @JsonCreator
        public static HistoryView fromWire(String value) {
            return Arrays.stream(values())
                .filter(view -> view.wire.equals(value))
                .findFirst()
                .orElseThrow(() ->
                    new IllegalArgumentException("Unsupported dashboard history view")
                );
        }
    }

    public enum Period implements Value {
        LAST_1_HOUR,
        LAST_6_HOURS,
        LAST_24_HOURS,
        LAST_7_DAYS,
        LAST_30_DAYS;

        @JsonValue
        public String wireValue() {
            return name();
        }

        @JsonCreator
        public static Period fromWire(String value) {
            return valueOf(value);
        }
    }
}

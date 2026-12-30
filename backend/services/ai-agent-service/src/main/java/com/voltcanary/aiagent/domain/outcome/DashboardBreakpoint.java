package com.voltcanary.aiagent.domain.outcome;

import com.voltcanary.aiagent.domain.DashboardOperationValues;
import java.util.Arrays;
import java.util.Optional;

/** Responsive layouts of a composed dashboard. Columns follow the owning composition contract. */
public enum DashboardBreakpoint {
    DESKTOP("desktop", 12),
    TABLET("tablet", 6),
    MOBILE("mobile", 1);

    private static final int HALF_WIDTH_DIVISOR = 2;
    private static final int THIRD_WIDTH_DIVISOR = 3;
    private static final int MIN_SPAN_COLUMNS = 1;

    private final String wire;
    private final int columns;

    DashboardBreakpoint(String wire, int columns) {
        this.wire = wire;
        this.columns = columns;
    }

    public String wireValue() {
        return wire;
    }

    public int columns() {
        return columns;
    }

    /** Columns occupied by a semantic width at this breakpoint. */
    public int span(DashboardOperationValues.Width width) {
        int span = switch (width) {
            case FULL -> columns;
            case HALF -> columns / HALF_WIDTH_DIVISOR;
            case THIRD -> columns / THIRD_WIDTH_DIVISOR;
        };
        return Math.max(MIN_SPAN_COLUMNS, span);
    }

    public static Optional<DashboardBreakpoint> recognized(String value) {
        return Arrays.stream(values())
            .filter(breakpoint -> breakpoint.wire.equals(value))
            .findFirst();
    }
}

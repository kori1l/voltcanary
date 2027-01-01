package com.voltcanary.dashboard.templates;

import java.util.Locale;

/** Screen classes of a stored dashboard layout, with the number of grid columns of each. */
enum LayoutBreakpoint {
    DESKTOP(12),
    TABLET(6),
    MOBILE(1);

    private final int columns;

    LayoutBreakpoint(int columns) {
        this.columns = columns;
    }

    int columns() {
        return columns;
    }

    /** Key of the layout in the dashboard definition. */
    String key() {
        return name().toLowerCase(Locale.ROOT);
    }
}

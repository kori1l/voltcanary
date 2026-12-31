package com.voltcanary.dashboard.templates;

import java.util.Arrays;
import java.util.Optional;
import lombok.RequiredArgsConstructor;

/** Share of the dashboard width that a panel may ask for. */
@RequiredArgsConstructor
enum PanelWidth {
    FULL(1),
    HALF(2),
    THIRD(3);

    private final int panelsPerRow;

    static Optional<PanelWidth> named(String name) {
        return Arrays.stream(values())
            .filter(width -> width.name().equals(name))
            .findFirst();
    }

    int columnsOf(int columns) {
        return Math.max(1, columns / panelsPerRow);
    }
}

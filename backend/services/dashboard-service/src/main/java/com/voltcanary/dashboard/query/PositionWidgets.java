package com.voltcanary.dashboard.query;

import com.voltcanary.dashboard.contract.PositionWidgetKind;

/** Widgets backed by the authorized source-bound position evidence contract. */
public final class PositionWidgets {

    private PositionWidgets() {}

    public static boolean contains(String type) {
        return PositionWidgetKind.fromType(type).isPresent();
    }
}

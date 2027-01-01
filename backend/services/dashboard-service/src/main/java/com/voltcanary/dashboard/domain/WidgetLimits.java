package com.voltcanary.dashboard.domain;

import java.time.Duration;

/** Bounds of the widget content that the editor, the composition and the queries share. */
public final class WidgetLimits {

    public static final int MAX_TITLE_CHARACTERS = 120;
    public static final int MAX_NOTE_CHARACTERS = 1000;
    public static final Duration MAX_POSITION_HISTORY = Duration.ofHours(24);

    private WidgetLimits() {}
}

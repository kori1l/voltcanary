package com.voltcanary.dashboard.templates;

import java.util.Locale;

/** Symbols that a template uses instead of real equipment. */
enum TemplateSlot {
    PRIMARY,
    EQUIPMENT,
    LOCATION;

    String wireValue() {
        return name().toLowerCase(Locale.ROOT);
    }

    boolean is(String slot) {
        return wireValue().equals(slot);
    }
}

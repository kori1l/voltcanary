package com.voltcanary.dashboard.templates;

import java.util.Locale;

/** Templates of the catalogue. */
enum TaskTemplateId {
    SHIFT,
    MY_DEVICES,
    REFRIGERATION,
    TECHNICIAN,
    ENERGY,
    WORKSPACE_MATRIX,
    AUTHORIZED_COHORT,
    LAUNDRY_WORKSHOP;

    String wireValue() {
        return name().toLowerCase(Locale.ROOT).replace('_', '-');
    }

    boolean is(DashboardTaskTemplates.Template template) {
        return wireValue().equals(template.id());
    }
}

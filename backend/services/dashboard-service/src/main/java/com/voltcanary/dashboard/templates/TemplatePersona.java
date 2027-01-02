package com.voltcanary.dashboard.templates;

import com.voltcanary.dashboard.i18n.DashboardMessages;

/** Reader for whom a template is described; it grants no rights. */
enum TemplatePersona {
    MANAGER(DashboardMessages.TEMPLATE_PERSONA_MANAGER),
    OWNER(DashboardMessages.TEMPLATE_PERSONA_OWNER),
    TECHNICIAN(DashboardMessages.TEMPLATE_PERSONA_TECHNICIAN),
    ANALYST(DashboardMessages.TEMPLATE_PERSONA_ANALYST),
    OPERATOR(DashboardMessages.TEMPLATE_PERSONA_OPERATOR);

    private final DashboardMessages title;

    TemplatePersona(DashboardMessages title) {
        this.title = title;
    }

    String title() {
        return title.text();
    }
}

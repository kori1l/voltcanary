package com.voltcanary.dashboard.templates;

/** Reader for whom a template is described; it grants no rights. */
enum TemplatePersona {
    MANAGER("Manager"),
    OWNER("Owner"),
    TECHNICIAN("Technician"),
    ANALYST("Analyst"),
    OPERATOR("Operator");

    private final String title;

    TemplatePersona(String title) {
        this.title = title;
    }

    String title() {
        return title;
    }
}

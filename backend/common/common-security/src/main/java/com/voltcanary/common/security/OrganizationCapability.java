package com.voltcanary.common.security;

/** Account-wide configuration rights. Data reads use ResourceAction separately. */
public enum OrganizationCapability {
    EQUIPMENT,
    SOURCES,
    DASHBOARDS,
    RULES,
    DELIVERY,
}

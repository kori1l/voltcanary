package com.voltcanary.alert.access;

import com.voltcanary.common.security.OrganizationCapability;
import com.voltcanary.common.web.OrganizationSelection;
import java.util.UUID;

public final class ConfigurationAccount {

    private ConfigurationAccount() {}

    public static UUID resolve(
        AlertAccessService access,
        String actor,
        OrganizationCapability capability
    ) {
        UUID workspace = OrganizationSelection.current();
        return workspace == null
            ? access.ownAccount(actor)
            : access.organizationAccount(actor, workspace, capability);
    }
}

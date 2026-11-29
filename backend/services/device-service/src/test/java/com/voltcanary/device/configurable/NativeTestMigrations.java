package com.voltcanary.device.configurable;

import com.voltcanary.common.test.OwnerMigrationChain;
import javax.sql.DataSource;

final class NativeTestMigrations {

    private NativeTestMigrations() {}

    static void apply(DataSource source) {
        OwnerMigrationChain.apply(
            source,
            "workspace_resource_grants",
            "configurable_native_",
            "native_"
        );
    }
}

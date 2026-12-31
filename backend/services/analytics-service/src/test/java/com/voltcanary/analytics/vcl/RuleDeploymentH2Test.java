package com.voltcanary.analytics.vcl;

import com.voltcanary.common.test.OwnerMigrationChain;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeAll;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

class RuleDeploymentH2Test extends RuleDeploymentContract {

    private static final DataSource SOURCE = new DriverManagerDataSource(
        "jdbc:h2:mem:vcl-rule-deployments;MODE=PostgreSQL;DB_CLOSE_DELAY=-1;DATABASE_TO_UPPER=false",
        "sa",
        ""
    );

    @BeforeAll
    static void migrate() {
        OwnerMigrationChain.apply(SOURCE, "vcl_");
    }

    @Override
    DataSource source() {
        return SOURCE;
    }
}

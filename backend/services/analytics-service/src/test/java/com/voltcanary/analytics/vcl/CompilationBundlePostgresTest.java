package com.voltcanary.analytics.vcl;

import com.voltcanary.common.test.OwnerMigrationChain;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

@Tag("docker")
@Testcontainers
@Tag("docker")
class CompilationBundlePostgresTest extends BundleStoreContract {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    private static DataSource source;

    @BeforeAll
    static void migrate() {
        source = new DriverManagerDataSource(
            POSTGRES.getJdbcUrl(),
            POSTGRES.getUsername(),
            POSTGRES.getPassword()
        );
        OwnerMigrationChain.apply(source, "vcl_");
    }

    @Override
    DataSource dataSource() {
        return source;
    }
}

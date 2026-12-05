package com.voltcanary.telemetry.repository;

import java.util.UUID;
import javax.sql.DataSource;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

class TelemetryMeasurementH2Test extends TelemetryMeasurementSqlContract {

    private final DataSource source = new DriverManagerDataSource(
        "jdbc:h2:mem:measurement-" + UUID.randomUUID() + ";MODE=PostgreSQL;DB_CLOSE_DELAY=-1",
        "sa",
        ""
    );

    @Override
    DataSource source() {
        return source;
    }
}

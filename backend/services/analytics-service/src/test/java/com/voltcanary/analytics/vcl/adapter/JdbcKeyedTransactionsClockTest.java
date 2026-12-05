package com.voltcanary.analytics.vcl.adapter;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class JdbcKeyedTransactionsClockTest {

    private static final Duration CLOCK_RESOLUTION_TOLERANCE = Duration.ofSeconds(1);

    @Test
    void readsTheActualH2StatementClock() throws Exception {
        try (
            var connection = DriverManager.getConnection(
                "jdbc:h2:mem:clock-" + UUID.randomUUID() + ";MODE=PostgreSQL"
            )
        ) {
            var before = Instant.now().minus(CLOCK_RESOLUTION_TOLERANCE);
            assertThat(JdbcKeyedTransactions.now(connection)).isBetween(
                before,
                Instant.now().plus(CLOCK_RESOLUTION_TOLERANCE)
            );
        }
    }

    @Test
    void unsupportedDatabaseDriversNeverSelectAnotherClock() throws Exception {
        for (String product : List.of("MySQL", "Unqualified database")) {
            var connection = mock(Connection.class);
            var metadata = mock(DatabaseMetaData.class);
            when(connection.getMetaData()).thenReturn(metadata);
            when(metadata.getDatabaseProductName()).thenReturn(product);
            var failure = assertThrows(SQLException.class, () ->
                JdbcKeyedTransactions.now(connection)
            );
            assertThat(failure.getMessage()).isEqualTo("Unsupported execution database clock");
            verify(connection, never()).prepareStatement(anyString());
        }
    }
}

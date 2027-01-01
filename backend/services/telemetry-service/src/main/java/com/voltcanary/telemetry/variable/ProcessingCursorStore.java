package com.voltcanary.telemetry.variable;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** Position in the change feed of processing bundles at the device owner. */
@Repository
@RequiredArgsConstructor
public class ProcessingCursorStore {

    private final JdbcTemplate jdbc;

    public long current() {
        return jdbc.queryForObject(
            "select cursor_value from variable_processing_cursor where id=1",
            Long.class
        );
    }

    /** Joins the caller's transaction and holds the row until it ends. */
    public long lock() {
        return jdbc.queryForObject(
            "select cursor_value from variable_processing_cursor where id=1 for update",
            Long.class
        );
    }

    public void move(long cursor) {
        jdbc.update("update variable_processing_cursor set cursor_value=? where id=1", cursor);
    }
}

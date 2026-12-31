package com.voltcanary.analytics.observability;

import lombok.RequiredArgsConstructor;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;

/** Values of gauges. A gauge must not throw, so a failed read has its own value. */
@RequiredArgsConstructor
final class MetricQueries {

    /** Zero would look like a healthy empty queue while the database cannot be read. */
    static final double UNKNOWN = Double.NaN;

    private final JdbcTemplate jdbcTemplate;

    double count(String sql, Object... args) {
        try {
            Long value = jdbcTemplate.queryForObject(sql, Long.class, args);
            return value == null ? 0 : value;
        } catch (RuntimeException unavailable) {
            return UNKNOWN;
        }
    }

    double ratio(String numeratorSql, String denominatorSql) {
        double denominator = count(denominatorSql);
        if (denominator <= 0) {
            return 0;
        }
        return count(numeratorSql) / denominator;
    }

    double average(String sql, Object... args) {
        try {
            Number value = jdbcTemplate.queryForObject(sql, Number.class, args);
            return value == null ? 0 : value.doubleValue();
        } catch (RuntimeException unavailable) {
            return UNKNOWN;
        }
    }

    /** Null when no row matches. */
    <T> T first(String sql, Class<T> type, Object... args) {
        try {
            return jdbcTemplate.queryForObject(sql, type, args);
        } catch (EmptyResultDataAccessException noRow) {
            return null;
        }
    }
}

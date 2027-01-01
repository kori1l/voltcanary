package com.voltcanary.device.repository;

import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** Reads location pointers from the database, not from the persistence context. */
@Repository
@RequiredArgsConstructor
public class LocationTreeRepository {

    /** @param parent null for a location at the top */
    public record Node(UUID parent) {}

    private final JdbcTemplate jdbc;

    public Optional<Node> find(UUID account, UUID location) {
        return jdbc
            .query(
                "select parent_id from locations where id=? and account_id=?",
                (row, index) -> new Node(row.getObject(1, UUID.class)),
                location,
                account
            )
            .stream()
            .findFirst();
    }
}

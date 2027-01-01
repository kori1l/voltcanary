package com.voltcanary.device.workspace;

import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
@RequiredArgsConstructor
public class OrganizationUnitRepository {

    public record Unit(UUID id, String name, UUID parentId, UUID locationId, long revision) {}

    private final JdbcTemplate jdbc;

    public List<Unit> list(UUID account) {
        return jdbc.query(
            """
            SELECT id, name, parent_id, location_id, revision FROM organization_units
            WHERE account_id = ? ORDER BY name, id
            """,
            (row, index) ->
                new Unit(
                    row.getObject("id", UUID.class),
                    row.getString("name"),
                    row.getObject("parent_id", UUID.class),
                    row.getObject("location_id", UUID.class),
                    row.getLong("revision")
                ),
            account
        );
    }

    public boolean lockLocation(UUID account, UUID location) {
        return !jdbc
            .queryForList(
                "SELECT id FROM locations WHERE account_id = ? AND id = ? FOR KEY SHARE",
                UUID.class,
                account,
                location
            )
            .isEmpty();
    }

    public void insert(UUID workspace, UUID account, Unit unit) {
        jdbc.update(
            """
            INSERT INTO organization_units(workspace_id, account_id, id, name, parent_id, location_id, revision)
            VALUES (?, ?, ?, ?, ?, ?, ?)
            """,
            workspace,
            account,
            unit.id(),
            unit.name(),
            unit.parentId(),
            unit.locationId(),
            unit.revision()
        );
    }

    public boolean update(UUID account, Unit unit, long expected) {
        return (
            jdbc.update(
                """
                UPDATE organization_units SET name = ?, parent_id = ?, location_id = ?, revision = ?
                WHERE account_id = ? AND id = ? AND revision = ?
                """,
                unit.name(),
                unit.parentId(),
                unit.locationId(),
                unit.revision(),
                account,
                unit.id(),
                expected
            ) > 0
        );
    }

    public boolean delete(UUID account, UUID id, long expected) {
        return (
            jdbc.update(
                "DELETE FROM organization_units WHERE account_id = ? AND id = ? AND revision = ?",
                account,
                id,
                expected
            ) > 0
        );
    }
}

package com.voltcanary.device.configurable.adapter;

import com.voltcanary.common.events.identity.AccountStatus;
import com.voltcanary.device.configurable.domain.CircleFeaturePolicy;
import com.voltcanary.device.configurable.port.CircleFeatureStore;
import com.voltcanary.vcl.VclCircleRevision;
import com.voltcanary.vcl.VclException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class JdbcCircleFeatures implements CircleFeatureStore {

    private static final int EXPECTED_ACCOUNT_MATCHES = 1;

    private final JdbcTemplate jdbc;

    public List<VclCircleRevision> page(UUID account, UUID after, int limit) {
        String sql = """
        SELECT r.feature_id,r.revision,r.longitude,r.latitude,r.radius_metres,r.digest
        FROM cfg_circle_feature f JOIN cfg_circle_feature_revision r
          ON f.id=r.feature_id AND f.head_revision=r.revision
        WHERE f.account_id=?
        """;
        var parameters = new ArrayList<Object>();
        parameters.add(account);
        if (after != null) {
            sql += " AND f.id>?";
            parameters.add(after);
        }
        parameters.add(limit);
        return jdbc.query(
            sql + " ORDER BY f.id LIMIT ?",
            (row, index) ->
                new VclCircleRevision(
                    row.getObject("feature_id", UUID.class),
                    account,
                    row.getLong("revision"),
                    new VclCircleRevision.Definition(
                        row.getDouble("longitude"),
                        row.getDouble("latitude"),
                        row.getString("radius_metres")
                    ),
                    row.getString("digest")
                ),
            parameters.toArray()
        );
    }

    public Optional<Long> head(UUID account, UUID id) {
        return jdbc
            .queryForList(
                "SELECT head_revision FROM cfg_circle_feature WHERE id=? AND account_id=?",
                Long.class,
                id,
                account
            )
            .stream()
            .findFirst();
    }

    public long count(UUID account) {
        return jdbc.queryForObject(
            "SELECT COUNT(*) FROM cfg_circle_feature WHERE account_id=?",
            Long.class,
            account
        );
    }

    public void advanceHead(UUID account, UUID id, long previous, long next) {
        if (previous == CircleFeaturePolicy.UNCREATED_REVISION) {
            try {
                jdbc.update(
                    "INSERT INTO cfg_circle_feature(id,account_id,head_revision) VALUES (?,?,?)",
                    id,
                    account,
                    next
                );
            } catch (DuplicateKeyException conflict) {
                throw new VclException("SPATIAL_FEATURE_UNAVAILABLE", "");
            }
        } else {
            jdbc.update(
                "UPDATE cfg_circle_feature SET head_revision=? WHERE id=? AND account_id=?",
                next,
                id,
                account
            );
        }
    }

    public void insertRevision(VclCircleRevision result) {
        jdbc.update(
            """
            INSERT INTO cfg_circle_feature_revision(feature_id,revision,longitude,latitude,radius_metres,digest)
            VALUES (?,?,?,?,?,?)
            """,
            result.id(),
            result.revision(),
            result.geometry().longitude(),
            result.geometry().latitude(),
            result.geometry().radiusMetres(),
            result.digest()
        );
    }

    public VclCircleRevision revision(UUID account, UUID id, long revision) {
        var rows = jdbc.query(
            """
            SELECT r.longitude,r.latitude,r.radius_metres,r.digest FROM cfg_circle_feature_revision r
            JOIN cfg_circle_feature f ON f.id=r.feature_id
            WHERE f.account_id=? AND r.feature_id=? AND r.revision=?
            """,
            (row, index) ->
                new VclCircleRevision(
                    id,
                    account,
                    revision,
                    new VclCircleRevision.Definition(
                        row.getDouble(1),
                        row.getDouble(2),
                        row.getString(3)
                    ),
                    row.getString(4)
                ),
            account,
            id,
            revision
        );
        if (rows.isEmpty()) {
            throw new VclException("SPATIAL_FEATURE_UNAVAILABLE", "");
        }
        return rows.getFirst();
    }

    public UUID account(UUID actor, boolean lock) {
        var rows = jdbc.queryForList(
            "SELECT id FROM accounts WHERE user_id=? AND status=?" + (lock ? " FOR UPDATE" : ""),
            UUID.class,
            actor,
            AccountStatus.ACTIVE.name()
        );
        if (rows.size() != EXPECTED_ACCOUNT_MATCHES) {
            throw new VclException("OWNER_ACCESS_REVOKED", "");
        }
        return rows.getFirst();
    }
}

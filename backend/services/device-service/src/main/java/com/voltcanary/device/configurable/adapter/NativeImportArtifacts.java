package com.voltcanary.device.configurable.adapter;

import com.voltcanary.device.configurable.domain.NativeImportLimits;
import com.voltcanary.device.configurable.port.NativeImports;
import com.voltcanary.vcl.VclException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.HexFormat;
import java.util.UUID;

/** Stored source files of imports: one per idempotency key, checked against their digest when read. */
final class NativeImportArtifacts {

    private NativeImportArtifacts() {}

    static NativeImports.Artifact store(
        Connection connection,
        Instant now,
        UUID account,
        UUID actor,
        String key,
        byte[] content
    ) throws SQLException {
        String hash = sha(content);
        JdbcNativeDatasetCatalog.execute(
            connection,
            "DELETE FROM cfg_import_artifact WHERE account_id=? AND expires_at<=?",
            account,
            time(now)
        );
        try (
            var query = connection.prepareStatement(
                "SELECT * FROM cfg_import_artifact WHERE account_id=? AND idempotency_key=?"
            )
        ) {
            query.setObject(1, account);
            query.setString(2, key);
            try (var rows = query.executeQuery()) {
                if (rows.next()) {
                    require(
                        actor.equals(rows.getObject("actor_id", UUID.class)) &&
                            hash.equals(rows.getString("sha256")),
                        "IDEMPOTENCY_KEY_REUSED"
                    );
                    return artifact(rows);
                }
            }
        }
        try (
            var query = connection.prepareStatement(
                "SELECT COUNT(*) FROM cfg_import_artifact WHERE account_id=?"
            )
        ) {
            query.setObject(1, account);
            NativeImportJobs.requireQuota(query, NativeImportLimits.MAX_ACTIVE_ARTIFACTS);
        }
        UUID id = UUID.randomUUID();
        Instant expiry = now.plus(NativeImportLimits.ARTIFACT_TTL).truncatedTo(ChronoUnit.MICROS);
        JdbcNativeDatasetCatalog.execute(
            connection,
            "INSERT INTO cfg_import_artifact(id,account_id,actor_id,idempotency_key,sha256,byte_count,content_base64,expires_at) VALUES(?,?,?,?,?,?,?,?)",
            id,
            account,
            actor,
            key,
            hash,
            content.length,
            Base64.getEncoder().encodeToString(content),
            time(expiry)
        );
        return new NativeImports.Artifact(id, hash, content.length, expiry);
    }

    static byte[] read(
        Connection connection,
        Instant now,
        UUID account,
        UUID actor,
        UUID id,
        String hash
    ) throws SQLException {
        try (
            var query = connection.prepareStatement(
                "SELECT * FROM cfg_import_artifact WHERE id=? AND account_id=? AND actor_id=?"
            )
        ) {
            query.setObject(1, id);
            query.setObject(2, account);
            query.setObject(3, actor);
            try (var rows = query.executeQuery()) {
                require(rows.next(), "ARTIFACT_UNAVAILABLE");
                require(
                    now.isBefore(rows.getObject("expires_at", OffsetDateTime.class).toInstant()),
                    "ARTIFACT_EXPIRED"
                );
                byte[] bytes;
                try {
                    bytes = Base64.getDecoder().decode(rows.getString("content_base64"));
                } catch (IllegalArgumentException invalid) {
                    throw new VclException("ARTIFACT_INTEGRITY", "");
                }
                require(
                    bytes.length == rows.getInt("byte_count") &&
                        sha(bytes).equals(hash) &&
                        hash.equals(rows.getString("sha256")),
                    "ARTIFACT_INTEGRITY"
                );
                return bytes;
            }
        }
    }

    private static NativeImports.Artifact artifact(ResultSet rows) throws SQLException {
        return new NativeImports.Artifact(
            rows.getObject("id", UUID.class),
            rows.getString("sha256"),
            rows.getInt("byte_count"),
            rows.getObject("expires_at", OffsetDateTime.class).toInstant()
        );
    }

    static String sha(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    private static OffsetDateTime time(Instant instant) {
        return OffsetDateTime.ofInstant(instant, ZoneOffset.UTC);
    }

    private static void require(boolean condition, String code) {
        if (!condition) {
            throw new VclException(code, "");
        }
    }
}

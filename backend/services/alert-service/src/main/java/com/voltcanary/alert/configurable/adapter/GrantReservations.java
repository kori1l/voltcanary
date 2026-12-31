package com.voltcanary.alert.configurable.adapter;

import com.voltcanary.alert.configurable.domain.GrantReview;
import com.voltcanary.alert.configurable.domain.GrantReviewStatus;
import com.voltcanary.alert.configurable.domain.ReviewedGrantLimits;
import com.voltcanary.alert.configurable.domain.RuleReservationStatus;
import com.voltcanary.vcl.VclCanonical;
import com.voltcanary.vcl.VclException;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.UUID;

/** What must hold under the account lock before a grant review is reserved. */
final class GrantReservations {

    private GrantReservations() {}

    static GrantReview replayed(
        Connection connection,
        UUID account,
        UUID actor,
        String key,
        String reservationDigest
    ) throws SQLException {
        try (
            var query = connection.prepareStatement(
                "SELECT * FROM cfg_grant_review WHERE account_id=? AND reservation_key_hash=?"
            )
        ) {
            query.setObject(1, account);
            query.setString(2, VclCanonical.sha256(key));
            try (var rows = query.executeQuery()) {
                if (rows.next()) {
                    var existing = GrantSql.review(rows);
                    require(
                        actor.equals(existing.actorId()) &&
                            key.equals(existing.reservationKey()) &&
                            reservationDigest.equals(rows.getString("reservation_digest")),
                        "IDEMPOTENCY_KEY_REUSED"
                    );
                    return existing;
                }
            }
        }
        return null;
    }

    record ParentReview(UUID ruleId, OffsetDateTime expiresAt) {}

    /** The rule review that reserved the rule. The grant review ends together with it. */
    static ParentReview parent(
        Connection connection,
        UUID account,
        UUID actor,
        UUID ruleReviewId
    ) throws SQLException {
        try (
            var query = connection.prepareStatement(
                "SELECT rule_id,expires_at FROM cfg_rule_review_reservation WHERE id=? AND account_id=? AND actor_id=? AND status=?"
            )
        ) {
            query.setObject(1, ruleReviewId);
            query.setObject(2, account);
            query.setObject(3, actor);
            query.setString(4, RuleReservationStatus.RESERVED.name());
            try (var rows = query.executeQuery()) {
                require(rows.next(), "REVIEW_UNAVAILABLE");
                var lease = rows.getObject(2, OffsetDateTime.class);
                require(GrantSql.now(connection).isBefore(lease.toInstant()), "REVIEW_EXPIRED");
                return new ParentReview(rows.getObject(1, UUID.class), lease);
            }
        }
    }

    static void requireFreeReview(Connection connection, UUID account) throws SQLException {
        try (
            var query = connection.prepareStatement(
                "SELECT COUNT(*) FROM cfg_grant_review WHERE account_id=? AND status IN (?,?,?,?)"
            )
        ) {
            query.setObject(1, account);
            query.setString(2, GrantReviewStatus.RESERVED.name());
            query.setString(3, GrantReviewStatus.PREPARED.name());
            query.setString(4, GrantReviewStatus.APPLYING.name());
            query.setString(5, GrantReviewStatus.UNKNOWN.name());
            try (var rows = query.executeQuery()) {
                rows.next();
                require(
                    rows.getLong(1) < ReviewedGrantLimits.MAX_ACTIVE_GRANT_REVIEWS,
                    "REVIEW_QUOTA"
                );
            }
        }
    }

    private static void require(boolean condition, String code) {
        if (!condition) {
            throw new VclException(code, "");
        }
    }
}

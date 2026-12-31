package com.voltcanary.device.commercial;

import com.voltcanary.common.web.Commercial.Plan;
import com.voltcanary.common.web.Commercial.State;
import com.voltcanary.device.commercial.Agreements.Revision;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
@RequiredArgsConstructor
public class CommercialAgreementRepository {

    private final JdbcTemplate jdbc;

    public List<Revision> findByAccount(UUID accountId) {
        return jdbc.query(
            """
            select r.id, r.agreement_id, r.payer_id, r.plan_kind, r.state,
                   r.starts_at, r.ends_at, r.period_days, r.price_micros, r.limits_json
            from usage_revision r
            join usage_allocation a on a.revision_id = r.id
            where a.account_id = ?
            order by r.starts_at desc, r.id
            """,
            (row, index) ->
                new Revision(
                    row.getObject("id", UUID.class),
                    row.getObject("agreement_id", UUID.class),
                    row.getObject("payer_id", UUID.class),
                    Plan.valueOf(row.getString("plan_kind")),
                    State.valueOf(row.getString("state")),
                    row.getTimestamp("starts_at").toInstant(),
                    row.getTimestamp("ends_at").toInstant(),
                    row.getInt("period_days"),
                    row.getLong("price_micros"),
                    row.getString("limits_json")
                ),
            accountId
        );
    }
}

package com.voltcanary.device.configurable.adapter;

import com.voltcanary.device.configurable.domain.NativeReviewKind;
import com.voltcanary.device.configurable.port.NativeReviewKinds;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class JdbcNativeReviewKinds implements NativeReviewKinds {

    private final JdbcTemplate jdbc;

    public List<NativeReviewKind> kinds(UUID account, UUID actor, UUID id) {
        return jdbc.query(
            """
            SELECT 'COLLECTION' FROM cfg_collection_review WHERE account_id=? AND actor_id=? AND id=?
            UNION ALL SELECT 'ROW' FROM cfg_row_review WHERE account_id=? AND actor_id=? AND id=?
            """,
            (row, index) -> NativeReviewKind.valueOf(row.getString(1)),
            account,
            actor,
            id,
            account,
            actor,
            id
        );
    }
}

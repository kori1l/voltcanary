package com.voltcanary.aiagent;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.aiagent.adapter.JdbcPlanStore;
import com.voltcanary.aiagent.model.AgentAction;
import com.voltcanary.aiagent.model.AgentPlan;
import com.voltcanary.aiagent.model.AgentTool;
import com.voltcanary.aiagent.model.ReviewedPlanStatus;
import com.voltcanary.aiagent.service.AuthorizedPlanningContext.Prepared;
import com.voltcanary.aiagent.service.AuthorizedPlanningContext.Scope;
import com.voltcanary.aiagent.settings.AiTaskProperties;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;

/** The injected clock decides when a review expires, without waiting or changing stored rows. */
class PlanStoreClockTest {

    private static final Instant SAVED_AT = Instant.parse("2026-01-01T00:00:00Z");

    private final AiTaskProperties properties = new AiTaskProperties();
    private final Scope owner = new Scope(UUID.randomUUID(), UUID.randomUUID());

    @Test
    void aReviewExpiresExactlyAtItsLimit() {
        var source = new DriverManagerDataSource(
            "jdbc:h2:mem:" + UUID.randomUUID() + ";MODE=PostgreSQL;DB_CLOSE_DELAY=-1",
            "sa",
            ""
        );
        var jdbc = new JdbcTemplate(source);
        jdbc.execute("create domain if not exists timestamptz as timestamp with time zone");
        new ResourceDatabasePopulator(
            new ClassPathResource("db/migration/V002__durable_reviewed_plans.sql")
        ).execute(source);
        var plan = plan();
        at(jdbc, SAVED_AT).save(plan, new Prepared(owner, Map.of(), List.of()));
        var limit = SAVED_AT.plus(properties.getExpiry());

        assertThat(at(jdbc, limit.minusMillis(1)).find(plan.id(), owner).status()).isEqualTo(
            ReviewedPlanStatus.READY
        );
        assertThat(at(jdbc, limit).find(plan.id(), owner).status()).isEqualTo(
            ReviewedPlanStatus.EXPIRED
        );
    }

    private JdbcPlanStore at(JdbcTemplate jdbc, Instant now) {
        return new JdbcPlanStore(
            jdbc,
            new ObjectMapper().findAndRegisterModules(),
            properties,
            Clock.fixed(now, ZoneOffset.UTC)
        );
    }

    private AgentPlan plan() {
        var action = new AgentAction(
            UUID.randomUUID(),
            AgentTool.CREATE_DEVICE,
            "Device",
            "Device",
            true,
            Map.of("name", "Device")
        );
        return new AgentPlan(
            UUID.randomUUID(),
            owner.userId(),
            "Create devices",
            "Review",
            "Review",
            List.of(),
            List.of(action),
            SAVED_AT
        );
    }
}

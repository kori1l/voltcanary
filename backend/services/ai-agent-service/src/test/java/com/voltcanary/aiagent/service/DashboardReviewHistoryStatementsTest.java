package com.voltcanary.aiagent.service;

import static com.voltcanary.common.test.SqlStatementCounter.statementsOf;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.aiagent.adapter.JdbcPlanStore;
import com.voltcanary.aiagent.model.AgentAction;
import com.voltcanary.aiagent.model.AgentPlan;
import com.voltcanary.aiagent.model.AgentTool;
import com.voltcanary.aiagent.port.PlanStore;
import com.voltcanary.aiagent.settings.AiTaskProperties;
import com.voltcanary.common.test.SqlStatementCounter;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;

class DashboardReviewHistoryStatementsTest {

    private static final int FEW = 2;
    private static final int MANY = 9;

    private final AuthorizedPlanningContext.Scope owner = new AuthorizedPlanningContext.Scope(
        UUID.randomUUID(),
        UUID.randomUUID()
    );

    @Test
    void readsEachAncestorWithOneStatement() throws Exception {
        var source = new DriverManagerDataSource(
            "jdbc:h2:mem:" + UUID.randomUUID() + ";MODE=PostgreSQL;DB_CLOSE_DELAY=-1",
            "sa",
            ""
        );
        new JdbcTemplate(source).execute(
            "create domain if not exists timestamptz as timestamp with time zone"
        );
        new ResourceDatabasePopulator(
            new ClassPathResource("db/migration/V002__durable_reviewed_plans.sql")
        ).execute(source);
        var store = new JdbcPlanStore(
            new JdbcTemplate(SqlStatementCounter.counting(source)),
            new ObjectMapper().findAndRegisterModules(),
            new AiTaskProperties(),
            Clock.systemUTC()
        );
        var history = new DashboardReviewHistory(store, mock(AuthorizedPlanningContext.class));
        var few = chain(store, FEW);
        var many = chain(store, MANY);

        int forFew = statementsOf(() -> history.previousIds(few.getLast())).size();
        int forMany = statementsOf(() -> history.previousIds(many.getLast())).size();

        assertThat(forMany - forFew).isEqualTo(MANY - FEW);
        assertThat(history.previousIds(many.getLast())).containsExactlyElementsOf(
            many
                .subList(0, many.size() - 1)
                .stream()
                .map(review -> review.plan().id())
                .toList()
        );
    }

    private List<PlanStore.Stored> chain(PlanStore store, int length) {
        var reviews = new ArrayList<PlanStore.Stored>();
        for (int index = 0; index < length; index++) {
            Map<String, Object> context = reviews.isEmpty()
                ? Map.of()
                : Map.of(
                      "_clarification",
                      Map.of("parentPlanId", reviews.getLast().plan().id().toString())
                  );
            reviews.add(
                store.save(
                    plan(),
                    new AuthorizedPlanningContext.Prepared(owner, context, List.of())
                )
            );
        }
        return reviews;
    }

    private AgentPlan plan() {
        return new AgentPlan(
            UUID.randomUUID(),
            owner.userId(),
            "Dashboard",
            "Review",
            "Review",
            List.of(),
            List.of(
                new AgentAction(
                    UUID.randomUUID(),
                    AgentTool.CREATE_DASHBOARD,
                    "Dashboard",
                    "Review",
                    true,
                    Map.of("definition", Map.of("name", "Dashboard"))
                )
            ),
            Instant.now()
        );
    }
}

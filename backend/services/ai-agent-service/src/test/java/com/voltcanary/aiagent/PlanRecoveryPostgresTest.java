package com.voltcanary.aiagent;

import java.util.UUID;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

@Testcontainers
@Tag("docker")
class PlanRecoveryPostgresTest {

    @Container
    static final PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine");

    private IntentScenarioSupport fixture() throws Exception {
        String schema = "recovery_" + UUID.randomUUID().toString().replace("-", "");
        new JdbcTemplate(source(postgres.getJdbcUrl())).execute("create schema " + schema);
        String separator = postgres.getJdbcUrl().contains("?") ? "&" : "?";
        return new IntentScenarioSupport(
            source(postgres.getJdbcUrl() + separator + "currentSchema=" + schema)
        );
    }

    private static DriverManagerDataSource source(String url) {
        return new DriverManagerDataSource(url, postgres.getUsername(), postgres.getPassword());
    }

    @Test
    void interruptedDispatchIsRecoverableFromItsReceipt() throws Exception {
        PlanRecoveryScenarioTest.verifyInterruptedDispatch(fixture());
    }

    @Test
    void lostCompletionIsReadFromTheCompletedReceipt() throws Exception {
        PlanRecoveryScenarioTest.verifyLostCompletion(fixture());
    }

    @Test
    void completedReceiptSurvivesReloadWithoutWrites() throws Exception {
        PlanRecoveryScenarioTest.verifyCompletedReload(fixture());
    }

    @Test
    void expiredQuestionGivesWayToANewPlan() throws Exception {
        PlanRecoveryScenarioTest.verifyExpiredQuestion(fixture());
    }

    @Test
    void expiredPlanOffersNoExecutableReview() throws Exception {
        PlanRecoveryScenarioTest.verifyExpiredReview(fixture());
    }
}

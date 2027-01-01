package com.voltcanary.aiagent.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.aiagent.adapter.CommercialAttempts;
import com.voltcanary.aiagent.adapter.JdbcAttemptLedger;
import com.voltcanary.aiagent.adapter.JdbcCollaborationStore;
import com.voltcanary.aiagent.adapter.JdbcContextCursors;
import com.voltcanary.aiagent.adapter.JdbcContextHistory;
import com.voltcanary.aiagent.adapter.JdbcIntentPlanStore;
import com.voltcanary.aiagent.adapter.JdbcPrivateKnowledge;
import com.voltcanary.aiagent.adapter.ScopedDomainContextLoaders;
import com.voltcanary.aiagent.adapter.ScopedReviewContext;
import com.voltcanary.aiagent.orchestration.collaboration.PrivateKnowledge;
import com.voltcanary.aiagent.orchestration.collaboration.RequirementAnswers;
import com.voltcanary.aiagent.orchestration.collaboration.RequirementChanges;
import com.voltcanary.aiagent.orchestration.collaboration.Requirements;
import com.voltcanary.aiagent.orchestration.context.ContextSources;
import com.voltcanary.aiagent.orchestration.contract.ProtocolValidator;
import com.voltcanary.aiagent.orchestration.plan.IntentPlanStore;
import com.voltcanary.aiagent.orchestration.routing.AttemptLedger;
import com.voltcanary.aiagent.port.PlanStore;
import com.voltcanary.aiagent.service.AuthorizedPlanningContext;
import com.voltcanary.aiagent.settings.AiAgentProperties;
import com.voltcanary.aiagent.settings.ConversationProperties;
import com.voltcanary.common.web.CommercialClient;
import java.time.Clock;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.client.RestClient;

/** Readers and persistence remain available independently of opt-in generation/context/domain wiring. */
@Configuration(proxyBeanMethods = false)
public class OrchestrationPersistenceConfiguration {

    private static final int COLLABORATION_QUERY_TIMEOUT_SECONDS = 10;

    @Bean
    @ConditionalOnProperty(name = "app.ai.knowledge.enabled", havingValue = "true")
    PrivateKnowledge privateKnowledge(JdbcTemplate jdbc) {
        var bypassesRowSecurity = jdbc.queryForObject(
            """
            SELECT rolsuper OR rolbypassrls FROM pg_roles WHERE rolname = current_user
            """,
            Boolean.class
        );
        if (!Boolean.FALSE.equals(bypassesRowSecurity)) {
            throw new IllegalStateException(
                "Private knowledge requires a PostgreSQL role subject to row-level security"
            );
        }
        var adapter = new JdbcPrivateKnowledge(new NamedParameterJdbcTemplate(jdbc));
        return new PrivateKnowledge(adapter, adapter, adapter);
    }

    @Bean
    Clock assistantClock() {
        return Clock.systemUTC();
    }

    @Bean
    JdbcIntentPlanStore intentPlanStore(
        JdbcTemplate jdbc,
        TransactionTemplate tx,
        ObjectMapper mapper,
        ProtocolValidator validator,
        ConversationProperties properties,
        JdbcCollaborationStore collaboration,
        Clock clock
    ) {
        return new JdbcIntentPlanStore(
            jdbc,
            tx,
            mapper,
            validator,
            clock,
            properties.getLease(),
            collaboration
        );
    }

    @Bean
    JdbcCollaborationStore collaborationStore(
        JdbcTemplate jdbc,
        TransactionTemplate tx,
        ObjectMapper mapper
    ) {
        // A template of its own, because the limit must not apply to the other stores.
        var limited = new JdbcTemplate(jdbc.getDataSource());
        limited.setQueryTimeout(COLLABORATION_QUERY_TIMEOUT_SECONDS);
        return new JdbcCollaborationStore(limited, tx, mapper);
    }

    @Bean
    RequirementAnswers requirementAnswers(ProtocolValidator validator) {
        return new RequirementAnswers(
            validator,
            new RequirementChanges((schema, value) -> {
                validator.validate("collab.VclLiteral", value);
                if (!"text-v1".equals(schema) || !"TEXT".equals(value.path("type").asText())) {
                    throw Requirements.invalid("SLOT_TYPE_MISMATCH");
                }
            })
        );
    }

    @Bean
    AttemptLedger attemptLedger(
        JdbcTemplate jdbc,
        TransactionTemplate tx,
        ObjectMapper mapper,
        Clock clock,
        CommercialClient commercial
    ) {
        return new CommercialAttempts(new JdbcAttemptLedger(jdbc, tx, mapper, clock), commercial);
    }

    @Bean
    ContextSources.History contextHistory(JdbcTemplate jdbc, Clock clock) {
        return new JdbcContextHistory(jdbc, clock);
    }

    @Bean
    JdbcContextCursors contextCursors(JdbcTemplate jdbc, Clock clock) {
        return new JdbcContextCursors(jdbc, clock);
    }

    @Bean
    ScopedDomainContextLoaders domainContextLoaders(
        ObjectMapper mapper,
        ProtocolValidator validator,
        AuthorizedPlanningContext authority,
        AiAgentProperties properties,
        RestClient.Builder builder,
        Clock clock
    ) {
        return new ScopedDomainContextLoaders(
            mapper,
            validator,
            authority,
            properties,
            builder,
            clock
        );
    }

    @Bean
    ContextSources.Reviews reviewedContext(
        PlanStore reviews,
        IntentPlanStore plans,
        AuthorizedPlanningContext authority,
        ProtocolValidator validator,
        ObjectMapper mapper
    ) {
        return new ScopedReviewContext(reviews, plans, authority, validator, mapper);
    }
}

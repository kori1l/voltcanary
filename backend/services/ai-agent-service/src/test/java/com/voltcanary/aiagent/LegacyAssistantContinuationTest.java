package com.voltcanary.aiagent;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.voltcanary.aiagent.conversation.ConversationStore;
import com.voltcanary.aiagent.model.AgentPlan;
import com.voltcanary.aiagent.service.AuthorizedPlanningContext;
import com.voltcanary.aiagent.service.LegacyAssistantContinuation;
import com.voltcanary.aiagent.settings.ConversationProperties;
import com.voltcanary.common.business.failure.ApplicationFailure;
import com.voltcanary.common.test.LanguageFixtures;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class LegacyAssistantContinuationTest {

    @Test
    void importsOriginalRequestAndExactQuestionOnceAndRejectsAnotherOwner() throws Exception {
        var f = new IntentScenarioSupport();
        var plan = new AgentPlan(
            UUID.randomUUID(),
            f.owner,
            LanguageFixtures.text(
                "ai-agent-service-ru-fixtures",
                "LegacyAssistantContinuationTest.sample1"
            ),
            LanguageFixtures.text(
                "ai-agent-service-ru-fixtures",
                "LegacyAssistantContinuationTest.sample2"
            ),
            LanguageFixtures.text(
                "ai-agent-service-ru-fixtures",
                "LegacyAssistantContinuationTest.sample3"
            ),
            List.of(),
            List.of(),
            f.now
        );
        f.reviews.save(
            plan,
            new AuthorizedPlanningContext.Prepared(f.session.owner(), Map.of(), List.of())
        );
        var history = new ConversationStore(
            f.jdbc,
            f.transactions,
            new ConversationProperties(),
            f.mapper,
            Clock.systemUTC()
        );
        var migration = new LegacyAssistantContinuation(
            f.reviews,
            history,
            f.mapper,
            f.transactions
        );
        UUID conversation = migration.prepare(f.session.owner(), plan.id());
        assertEquals(conversation, migration.prepare(f.session.owner(), plan.id()));
        var messages = history.messages(f.session.owner(), conversation, 0, 10).items();
        assertEquals(2, messages.size());
        assertEquals(
            LanguageFixtures.text(
                "ai-agent-service-ru-fixtures",
                "LegacyAssistantContinuationTest.sample4"
            ),
            messages.getFirst().text()
        );
        assertEquals(
            LanguageFixtures.text(
                "ai-agent-service-ru-fixtures",
                "LegacyAssistantContinuationTest.sample5"
            ),
            messages.getLast().text()
        );
        assertEquals(plan.id(), messages.getLast().planId());
        assertThrows(ApplicationFailure.class, () ->
            migration.prepare(
                new AuthorizedPlanningContext.Scope(UUID.randomUUID(), UUID.randomUUID()),
                plan.id()
            )
        );
    }
}

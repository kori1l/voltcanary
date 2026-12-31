package com.voltcanary.aiagent.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.aiagent.conversation.ConversationCompletion;
import com.voltcanary.aiagent.conversation.ConversationContracts;
import com.voltcanary.aiagent.conversation.ConversationStore;
import com.voltcanary.aiagent.orchestration.contract.SkillRegistry;
import com.voltcanary.aiagent.port.PlanStore;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.transaction.support.TransactionTemplate;

/** Import immutable legacy request/question context once; no provider call or domain mutation. */
@RequiredArgsConstructor
public final class LegacyAssistantContinuation {

    private static final long INITIAL_CONVERSATION_REVISION = 0L;

    private final PlanStore reviews;
    private final ConversationStore conversations;
    private final ObjectMapper mapper;
    private final TransactionTemplate transactions;

    public UUID prepare(AuthorizedPlanningContext.Scope owner, UUID reviewId) {
        // The calling application already revalidates the original review's resource access.
        var saved = reviews.find(reviewId, owner);
        UUID conversation = UUID.nameUUIDFromBytes(
            ("spring-ai-import:" + owner + ":" + reviewId).getBytes(StandardCharsets.UTF_8)
        );
        UUID requestId = UUID.nameUUIDFromBytes(
            (conversation + ":original").getBytes(StandardCharsets.UTF_8)
        );
        conversations.create(owner, conversation);
        var request = new ConversationContracts.Submit(
            requestId,
            INITIAL_CONVERSATION_REVISION,
            saved.plan().userMessage(),
            Map.of(),
            null,
            saved.plan().providerId(),
            saved.plan().modelConfigId(),
            null,
            false,
            null
        );
        String digest = SkillRegistry.digest(mapper.valueToTree(request).toString());
        transactions.executeWithoutResult(transaction -> {
            var imported = conversations.begin(owner, conversation, request, digest);
            if (imported.claimed()) {
                conversations.finish(
                    owner,
                    conversation,
                    requestId,
                    reviewId,
                    null,
                    saved.plan().explanation(),
                    ConversationCompletion.COMPLETED
                );
            }
        });
        return conversation;
    }
}

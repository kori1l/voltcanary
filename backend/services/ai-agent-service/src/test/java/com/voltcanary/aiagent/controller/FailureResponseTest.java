package com.voltcanary.aiagent.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.voltcanary.aiagent.domain.AiAgentFailure;
import com.voltcanary.aiagent.domain.AiModelConfig;
import com.voltcanary.aiagent.domain.AiModelProvider;
import com.voltcanary.aiagent.exception.AiAgentExceptionHandler;
import com.voltcanary.aiagent.exception.ModelPlanningFailedException;
import com.voltcanary.aiagent.i18n.AssistantMessages;
import com.voltcanary.aiagent.orchestration.plan.IntentPlans;
import com.voltcanary.aiagent.repository.AiModelConfigRepository;
import com.voltcanary.aiagent.repository.AiModelProviderRepository;
import com.voltcanary.aiagent.repository.AiModelProviderSecretRepository;
import com.voltcanary.aiagent.security.AuthenticatedUser;
import com.voltcanary.aiagent.security.JwtIdentityService;
import com.voltcanary.aiagent.service.AiModelProviderCapabilityRegistry;
import com.voltcanary.aiagent.service.AiModelProviderService;
import com.voltcanary.aiagent.service.AiModelSelectionService;
import com.voltcanary.aiagent.service.AiSecretEncryptionService;
import com.voltcanary.aiagent.service.DashboardTaskConversation;
import com.voltcanary.aiagent.service.DefaultProviderStatus;
import com.voltcanary.aiagent.service.PrimaryAssistant;
import com.voltcanary.aiagent.settings.AiAgentProperties;
import com.voltcanary.common.business.failure.FailureKind;
import com.voltcanary.common.security.UserRole;
import com.voltcanary.common.web.ApplicationFailureHandler;
import java.time.Clock;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

/** Status and error text of representative endpoints, through both exception handlers. */
class FailureResponseTest {

    private final AuthenticatedUser user = new AuthenticatedUser(
        UUID.randomUUID(),
        "owner@example.test",
        UserRole.USER
    );
    private final UUID provider = UUID.randomUUID();
    private final UUID resource = UUID.randomUUID();
    private final AiModelProviderRepository providers = mock(AiModelProviderRepository.class);
    private final AiModelConfigRepository models = mock(AiModelConfigRepository.class);
    private final PrimaryAssistant assistant = mock(PrimaryAssistant.class);
    private final DashboardTaskConversation tasks = mock(DashboardTaskConversation.class);
    private MockMvc api;

    @BeforeEach
    void endpoints() {
        var identity = mock(JwtIdentityService.class);
        when(identity.parseBearerToken(any())).thenReturn(user);
        var selection = new AiModelSelectionService(providers, models, Clock.systemUTC());
        var controller = new AiAgentController(
            identity,
            tasks,
            new AiAgentProperties(),
            mock(AiModelProviderCapabilityRegistry.class),
            new AiModelProviderService(
                providers,
                mock(AiModelProviderSecretRepository.class),
                models,
                selection,
                mock(AiModelProviderCapabilityRegistry.class),
                mock(AiSecretEncryptionService.class),
                Clock.systemUTC()
            ),
            selection,
            mock(DefaultProviderStatus.class),
            assistant
        );
        // The shared handler is named first on purpose: the order must not decide the answer.
        api = MockMvcBuilders.standaloneSetup(controller)
            .setControllerAdvice(new ApplicationFailureHandler(), new AiAgentExceptionHandler())
            .build();
    }

    @Test
    void aForeignProviderIsNotFound() throws Exception {
        api.perform(get("/ai-agent/model-providers/{id}", provider))
            .andExpect(status().isNotFound())
            .andExpect(status().reason("Model provider not found"));
    }

    @Test
    void aProviderWithoutModelsCannotBeTested() throws Exception {
        var stored = new AiModelProvider();
        stored.setId(provider);
        when(providers.findByIdAndAccountId(provider, user.accountId())).thenReturn(
            Optional.of(stored)
        );
        api.perform(post("/ai-agent/model-providers/{id}/test", provider))
            .andExpect(status().isBadRequest())
            .andExpect(status().reason("Provider has no models"));
    }

    @Test
    void aDisabledModelCannotBecomeTheDefault() throws Exception {
        var disabled = new AiModelConfig();
        disabled.setEnabled(false);
        when(providers.findForUpdateByIdAndAccountId(provider, user.accountId())).thenReturn(
            Optional.of(new AiModelProvider())
        );
        when(models.findByIdAndProviderId(resource, provider)).thenReturn(Optional.of(disabled));
        api.perform(
            post("/ai-agent/model-providers/{id}/models/{model}/set-default", provider, resource)
        )
            .andExpect(status().isBadRequest())
            .andExpect(status().reason("Disabled model cannot be default"));
    }

    @Test
    void anExpiredTaskIsGone() throws Exception {
        when(tasks.recover(any(), any(), any(), any())).thenThrow(
            AiAgentFailure.DASHBOARD_TASK_EXPIRED.because("Dashboard task expired")
        );
        api.perform(get("/ai-agent/dashboard-tasks/{id}", resource))
            .andExpect(status().isGone())
            .andExpect(status().reason("Dashboard task expired"));
    }

    @Test
    void anUnusableModelAnswerKeepsItsCodeAndLocalizedMessage() throws Exception {
        when(assistant.readPlan(any(), any(), any())).thenThrow(
            new ModelPlanningFailedException(true)
        );
        api.perform(get("/ai-agent/plans/{id}", resource))
            .andExpect(status().isBadGateway())
            .andExpect(jsonPath("$.code").value("MODEL_OUTPUT_LIMIT"))
            .andExpect(
                jsonPath("$.message").value(
                    AssistantMessages.THE_MODEL_EXHAUSTED_THE_CONFIGURED_RESPONSE_BUDGET_INCREASE_MAXIMUM.text()
                )
            );
    }

    @Test
    void aRejectedPlanAnswersWithItsCode() throws Exception {
        when(assistant.readPlan(any(), any(), any())).thenThrow(
            new IntentPlans.Rejected(FailureKind.EXPIRED, "PLAN_EXPIRED")
        );
        api.perform(get("/ai-agent/plans/{id}", resource))
            .andExpect(status().isGone())
            .andExpect(jsonPath("$.code").value("PLAN_EXPIRED"))
            .andExpect(jsonPath("$.message").value("PLAN_EXPIRED"));
    }
}

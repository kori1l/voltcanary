package com.voltcanary.aiagent.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import com.voltcanary.aiagent.domain.AiModelAuthType;
import com.voltcanary.aiagent.domain.AiModelConfig;
import com.voltcanary.aiagent.domain.AiModelProvider;
import com.voltcanary.aiagent.domain.AiModelProviderStatus;
import com.voltcanary.aiagent.domain.AiModelProviderType;
import com.voltcanary.aiagent.repository.AiModelConfigRepository;
import com.voltcanary.aiagent.repository.AiModelProviderRepository;
import com.voltcanary.aiagent.repository.AiModelProviderSecretRepository;
import com.voltcanary.aiagent.security.AuthenticatedUser;
import com.voltcanary.common.security.UserRole;
import java.time.Clock;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class AiModelProviderListTest {

    @Test
    void modelsOfAllProvidersAreReadWithOneQuery() {
        var user = new AuthenticatedUser(UUID.randomUUID(), "owner@example.test", UserRole.USER);
        var first = provider();
        var second = provider();
        var empty = provider();
        var providers = mock(AiModelProviderRepository.class);
        var models = mock(AiModelConfigRepository.class);
        when(providers.findByAccountIdOrderByCreatedAtDesc(user.accountId())).thenReturn(
            List.of(first, second, empty)
        );
        when(models.findByProviderIdInOrderByCreatedAtAsc(any())).thenReturn(
            List.of(model(second, "b-1"), model(first, "a-1"), model(second, "b-2"))
        );
        var service = new AiModelProviderService(
            providers,
            mock(AiModelProviderSecretRepository.class),
            models,
            mock(AiModelSelectionService.class),
            mock(AiModelProviderCapabilityRegistry.class),
            mock(AiSecretEncryptionService.class),
            Clock.systemUTC()
        );

        var listed = service.list(user);

        assertThat(listed)
            .extracting(provider ->
                provider
                    .models()
                    .stream()
                    .map(model -> model.modelId())
                    .toList()
            )
            .containsExactly(List.of("a-1"), List.of("b-1", "b-2"), List.of());
        verify(models, times(1)).findByProviderIdInOrderByCreatedAtAsc(
            List.of(first.getId(), second.getId(), empty.getId())
        );
        verifyNoMoreInteractions(models);
    }

    private static AiModelProvider provider() {
        var provider = new AiModelProvider();
        provider.setId(UUID.randomUUID());
        provider.setProviderType(AiModelProviderType.OPENAI);
        provider.setStatus(AiModelProviderStatus.ACTIVE);
        provider.setAuthType(AiModelAuthType.API_KEY);
        return provider;
    }

    private static AiModelConfig model(AiModelProvider provider, String modelId) {
        var model = new AiModelConfig();
        model.setId(UUID.randomUUID());
        model.setProviderId(provider.getId());
        model.setModelId(modelId);
        return model;
    }
}

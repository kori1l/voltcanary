package com.voltcanary.aiagent.llm.adapter;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.voltcanary.aiagent.domain.AiModelAuthType;
import com.voltcanary.aiagent.domain.AiModelConfig;
import com.voltcanary.aiagent.domain.AiModelProvider;
import com.voltcanary.aiagent.domain.AiModelProviderStatus;
import com.voltcanary.aiagent.domain.AiModelSecretType;
import com.voltcanary.aiagent.repository.AiModelConfigRepository;
import com.voltcanary.aiagent.repository.AiModelProviderRepository;
import com.voltcanary.aiagent.repository.AiModelProviderSecretRepository;
import com.voltcanary.aiagent.security.AuthenticatedUser;
import com.voltcanary.aiagent.service.AiSecretEncryptionService;
import com.voltcanary.common.security.UserRole;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

class AiModelResolverTest {

    @ParameterizedTest
    @EnumSource(AiModelAuthType.class)
    void credentialFreeResolutionRespectsProviderAuthenticationType(AiModelAuthType authType) {
        var providers = mock(AiModelProviderRepository.class);
        var models = mock(AiModelConfigRepository.class);
        var secrets = mock(AiModelProviderSecretRepository.class);
        var encryption = mock(AiSecretEncryptionService.class);
        var actor = new AuthenticatedUser(
            UUID.randomUUID(),
            "operator@example.test",
            UserRole.USER
        );
        var provider = new AiModelProvider();
        provider.setId(UUID.randomUUID());
        provider.setStatus(AiModelProviderStatus.ACTIVE);
        provider.setAuthType(authType);
        var model = new AiModelConfig();
        model.setId(UUID.randomUUID());
        model.setEnabled(true);
        when(providers.findByIdAndAccountId(provider.getId(), actor.accountId())).thenReturn(
            Optional.of(provider)
        );
        when(models.findByIdAndProviderId(model.getId(), provider.getId())).thenReturn(
            Optional.of(model)
        );
        when(
            secrets.findByProviderIdAndSecretType(provider.getId(), AiModelSecretType.API_KEY)
        ).thenReturn(Optional.empty());

        var result = new AiModelResolver(providers, models, secrets, encryption).resolve(
            actor,
            provider.getId(),
            model.getId()
        );

        switch (authType) {
            case NONE -> assertThat(result).isPresent();
            case API_KEY -> assertThat(result).isEmpty();
        }
    }
}

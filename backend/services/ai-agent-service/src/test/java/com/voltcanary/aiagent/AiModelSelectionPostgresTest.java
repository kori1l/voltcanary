package com.voltcanary.aiagent;

import static org.assertj.core.api.Assertions.assertThat;

import com.voltcanary.aiagent.domain.AiModelAuthType;
import com.voltcanary.aiagent.domain.AiModelProvider;
import com.voltcanary.aiagent.domain.AiModelProviderStatus;
import com.voltcanary.aiagent.domain.AiModelProviderType;
import com.voltcanary.aiagent.dto.CreateModelConfigRequest;
import com.voltcanary.aiagent.dto.ModelConfigResponse;
import com.voltcanary.aiagent.repository.AiModelProviderRepository;
import com.voltcanary.aiagent.security.AuthenticatedUser;
import com.voltcanary.aiagent.service.AiModelSelectionService;
import com.voltcanary.common.security.UserRole;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

@Testcontainers
@Tag("docker")
@SpringBootTest(
    properties = { "spring.flyway.enabled=true", "spring.jpa.hibernate.ddl-auto=validate" }
)
class AiModelSelectionPostgresTest {

    private static final String POSTGRES_IMAGE = "postgres:16-alpine";
    private static final String TEST_PROVIDER_NAME = "Selection test provider";
    private static final String EXISTING_MODEL = "existing-test-model";
    private static final String REPLACEMENT_MODEL = "replacement-test-model";
    private static final String ACTOR_EMAIL = "model-selection@example.test";
    private static final int SELECTION_WORKERS = 2;
    private static final long SELECTION_TIMEOUT_SECONDS = 10;

    @Container
    static final PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>(POSTGRES_IMAGE);

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", postgres::getJdbcUrl);
        registry.add("spring.datasource.username", postgres::getUsername);
        registry.add("spring.datasource.password", postgres::getPassword);
    }

    @Autowired
    private AiModelProviderRepository providers;

    @Autowired
    private AiModelSelectionService selection;

    private AuthenticatedUser actor;
    private UUID providerId;

    @BeforeEach
    void createProvider() {
        actor = new AuthenticatedUser(UUID.randomUUID(), ACTOR_EMAIL, UserRole.USER);
        providerId = UUID.randomUUID();
        var provider = new AiModelProvider();
        provider.setId(providerId);
        provider.setAccountId(actor.accountId());
        provider.setCreatedByUserId(actor.userId());
        provider.setName(TEST_PROVIDER_NAME);
        provider.setProviderType(AiModelProviderType.OPENAI);
        provider.setStatus(AiModelProviderStatus.ACTIVE);
        provider.setAuthType(AiModelAuthType.NONE);
        provider.setDefaultProvider(true);
        Instant now = Instant.now();
        provider.setCreatedAt(now);
        provider.setUpdatedAt(now);
        providers.saveAndFlush(provider);
    }

    @Test
    void switchesBetweenExistingModelsAndCanRepeatTheSelection() {
        var original = createModel(EXISTING_MODEL, false);
        var replacement = createModel(REPLACEMENT_MODEL, false);

        assertThat(selection.setDefault(actor, providerId, replacement.id()).isDefault()).isTrue();
        assertDefault(replacement.id());
        assertThat(selection.setDefault(actor, providerId, replacement.id()).isDefault()).isTrue();
        assertThat(selection.setDefault(actor, providerId, original.id()).isDefault()).isTrue();
        assertDefault(original.id());
    }

    @Test
    void creatingAReplacementDefaultPreservesBothModelConfigurations() {
        createModel(EXISTING_MODEL, false);
        var replacement = createModel(REPLACEMENT_MODEL, true);

        assertDefault(replacement.id());
        assertThat(selection.list(actor, providerId))
            .extracting(ModelConfigResponse::modelId)
            .containsExactly(EXISTING_MODEL, REPLACEMENT_MODEL);
    }

    @Test
    void concurrentDefaultWritesBothCommitWithOneDefaultRemaining() throws Exception {
        var original = createModel(EXISTING_MODEL, false);
        try (var workers = Executors.newFixedThreadPool(SELECTION_WORKERS)) {
            var replacement = workers.submit(() -> createModel(REPLACEMENT_MODEL, true));
            var reselect = workers.submit(() ->
                selection.setDefault(actor, providerId, original.id())
            );
            assertThat(
                replacement.get(SELECTION_TIMEOUT_SECONDS, TimeUnit.SECONDS).isDefault()
            ).isTrue();
            assertThat(
                reselect.get(SELECTION_TIMEOUT_SECONDS, TimeUnit.SECONDS).isDefault()
            ).isTrue();
        }
        assertThat(selection.list(actor, providerId))
            .filteredOn(ModelConfigResponse::isDefault)
            .hasSize(1);
    }

    private ModelConfigResponse createModel(String modelId, boolean makeDefault) {
        return selection.create(
            actor,
            providerId,
            new CreateModelConfigRequest(
                modelId,
                modelId,
                true,
                makeDefault,
                null,
                null,
                null,
                null,
                false,
                true,
                null
            )
        );
    }

    private void assertDefault(UUID expectedId) {
        assertThat(selection.list(actor, providerId))
            .filteredOn(ModelConfigResponse::isDefault)
            .extracting(ModelConfigResponse::id)
            .containsExactly(expectedId);
    }
}

package com.voltcanary.aiagent.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.aiagent.adapter.PrivateKnowledgeSearchLoader;
import com.voltcanary.aiagent.adapter.ScopedDomainContextLoaders;
import com.voltcanary.aiagent.llm.springai.SpringAiCapabilityEmbeddings;
import com.voltcanary.aiagent.nativeops.NativeOwnerClient;
import com.voltcanary.aiagent.nativeops.NativeSourceCaptureLoader;
import com.voltcanary.aiagent.orchestration.collaboration.CollaborationStore;
import com.voltcanary.aiagent.orchestration.collaboration.PrivateKnowledge;
import com.voltcanary.aiagent.orchestration.context.ContextLoading;
import com.voltcanary.aiagent.orchestration.context.ContextSources;
import com.voltcanary.aiagent.orchestration.context.ConversationHistoryLoader;
import com.voltcanary.aiagent.orchestration.contract.ProtocolValidator;
import com.voltcanary.aiagent.orchestration.contract.SkillRegistry;
import com.voltcanary.aiagent.service.PrimaryDomain;
import com.voltcanary.aiagent.service.PrimarySkillPackages;
import com.voltcanary.aiagent.settings.PrimaryAssistantProperties;
import com.voltcanary.aiagent.settings.WidgetEmbeddingProperties;
import io.micrometer.observation.ObservationRegistry;
import java.time.Clock;
import java.util.ArrayList;
import java.util.UUID;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Builds the skill catalogue and the context loaders that its skills may use. */
@Configuration(proxyBeanMethods = false)
class PrimaryContextConfiguration {

    @Bean
    PrimaryContextDefinitions primaryContextDefinitions(
        ObjectMapper mapper,
        ScopedDomainContextLoaders scoped,
        PrimaryAssistantProperties properties,
        NativeOwnerClient nativeOwner,
        CollaborationStore collaboration,
        ObjectProvider<PrivateKnowledge> knowledge,
        WidgetEmbeddingProperties embeddings,
        ObservationRegistry observations,
        Clock clock,
        @Value("${app.ai.knowledge.vector-generation:}") String vectorGeneration
    ) {
        var definitions = new ArrayList<>(scoped.definitions());
        if (properties.isNativeDataEnabled()) {
            definitions.add(new NativeSourceCaptureLoader(nativeOwner, mapper, clock).definition());
        }
        knowledge.ifAvailable(index -> {
            if (!vectorGeneration.isBlank() && !embeddings.enabled()) {
                throw new IllegalStateException(
                    "Private knowledge vector search requires configured embeddings"
                );
            }
            var generation = vectorGeneration.isBlank() ? null : UUID.fromString(vectorGeneration);
            var embedder =
                generation == null
                    ? null
                    : new SpringAiCapabilityEmbeddings(embeddings, observations);
            definitions.add(
                PrivateKnowledgeSearchLoader.definition(
                    mapper,
                    clock,
                    collaboration,
                    index,
                    generation,
                    embedder
                )
            );
            definitions.add(
                PrivateKnowledgeSearchLoader.resolveDefinition(mapper, clock, collaboration, index)
            );
        });
        return new PrimaryContextDefinitions(definitions);
    }

    @Bean
    SkillRegistry primarySkillRegistry(
        ObjectMapper mapper,
        ProtocolValidator validator,
        PrimaryContextDefinitions definitions
    ) {
        return new SkillRegistry(
            validator,
            PrimarySkillPackages.build(mapper, validator, definitions.values())
        );
    }

    @Bean
    ContextLoading primaryContextLoading(
        ObjectMapper mapper,
        ProtocolValidator validator,
        SkillRegistry registry,
        PrimaryContextDefinitions definitions,
        ContextSources.Cursors cursors,
        ContextSources.History history,
        @Qualifier(PrimaryRuntimeConfiguration.DOMAIN) PrimaryDomain domain,
        Clock clock
    ) {
        var loaders = new ArrayList<ContextSources.Loader>();
        definitions.values().forEach(definition -> loaders.add(definition.loader()));
        loaders.add(domain);
        loaders.add(new ConversationHistoryLoader(history, mapper, validator, clock));
        return new ContextLoading(mapper, registry, validator, cursors, loaders, clock);
    }
}

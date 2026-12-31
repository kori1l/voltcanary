package com.voltcanary.aiagent.llm.springai;

import com.anthropic.models.messages.ToolChoiceAny;
import com.google.genai.Client;
import com.google.genai.types.HttpOptions;
import com.google.genai.types.HttpRetryOptions;
import com.openai.client.OpenAIClientImpl;
import com.openai.core.ClientOptions;
import com.voltcanary.aiagent.domain.AiModelProviderType;
import com.voltcanary.aiagent.llm.AiResolvedModel;
import com.voltcanary.aiagent.port.TraceStatus;
import com.voltcanary.aiagent.trace.AssistantTrace;
import com.voltcanary.aiagent.trace.LocalModelCapture;
import io.micrometer.observation.ObservationRegistry;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.springframework.ai.anthropic.AnthropicChatModel;
import org.springframework.ai.anthropic.AnthropicChatOptions;
import org.springframework.ai.anthropic.AnthropicSetup;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.google.genai.GoogleGenAiChatModel;
import org.springframework.ai.google.genai.GoogleGenAiChatOptions;
import org.springframework.ai.openai.OpenAiChatModel;
import org.springframework.ai.openai.OpenAiChatOptions;
import org.springframework.ai.openai.http.okhttp.SpringAiOpenAiHttpClient;
import org.springframework.core.retry.RetryPolicy;
import org.springframework.core.retry.RetryTemplate;

/** Per-exchange SDK ownership: credentials, connection lifecycle and options never cross accounts. */
public final class SpringAiModels {

    private final ObservationRegistry observations;

    SpringAiModels(ObservationRegistry observations) {
        this.observations = observations;
    }

    public record Lease(ChatModel model, AutoCloseable client) implements AutoCloseable {
        @Override
        public void close() {
            try {
                client.close();
            } catch (Exception cleanupFailure) {
                // A completed provider exchange must not become retryable because connection cleanup failed.
                AssistantTrace.event(
                    "CAPTURE",
                    TraceStatus.UNKNOWN,
                    "PROVIDER_CLIENT_CLEANUP_FAILED",
                    Map.of()
                );
            }
        }
    }

    public Lease open(
        AiResolvedModel selected,
        long remainingMillis,
        String schema,
        boolean tools
    ) {
        var config = selected.modelConfig();
        Double temperature =
            config.getTemperature() == null ? null : config.getTemperature().doubleValue();
        Double topP = config.getTopP() == null ? null : config.getTopP().doubleValue();
        long configured =
            config.getTimeoutMs() == null ? 30_000 : Math.max(1_000, config.getTimeoutMs());
        var timeout = Duration.ofMillis(Math.max(1, Math.min(remainingMillis, configured)));
        int output = Math.min(
            12_000,
            config.getMaxOutputTokens() == null ? 12_000 : config.getMaxOutputTokens()
        );
        String base = selected.provider().getBaseUrl().replaceAll("/+$", "");
        var settings = new Settings(base, timeout, output, temperature, topP);
        return switch (selected.provider().getProviderType()) {
            case ANTHROPIC -> anthropic(selected, settings, schema, tools);
            case GEMINI -> gemini(selected, settings, schema, tools);
            case
                OPENAI,
                OPENAI_COMPATIBLE,
                DEEPSEEK,
                MISTRAL,
                XAI,
                GROQ,
                OPENROUTER,
                // These registered providers expose the Chat Completions contract.
                OLLAMA_LOCAL -> chatCompletions(selected, settings, schema, tools);
        };
    }

    private record Settings(
        String base,
        Duration timeout,
        int output,
        Double temperature,
        Double topP
    ) {}

    private Lease anthropic(
        AiResolvedModel selected,
        Settings settings,
        String schema,
        boolean tools
    ) {
        var client = AnthropicSetup.setupSyncClient(
            settings.base(),
            selected.apiKey(),
            settings.timeout(),
            0,
            null,
            Map.of()
        );
        var options = AnthropicChatOptions.builder()
            .model(selected.modelConfig().getModelId())
            .maxTokens(settings.output())
            .temperature(settings.temperature())
            .topP(settings.topP())
            .maxRetries(0)
            .timeout(settings.timeout());
        if (schema != null && !tools) {
            options.outputSchema(schema);
        }
        if (tools) {
            options.toolChoice(
                com.anthropic.models.messages.ToolChoice.ofAny(
                    ToolChoiceAny.builder().disableParallelToolUse(true).build()
                )
            );
        }
        return new Lease(
            AnthropicChatModel.builder()
                .anthropicClient(client)
                .anthropicClientAsync(client.async())
                .options(options.build())
                .observationRegistry(observations)
                .build(),
            client::close
        );
    }

    private Lease gemini(
        AiResolvedModel selected,
        Settings settings,
        String schema,
        boolean tools
    ) {
        var http = HttpOptions.builder()
            .baseUrl(settings.base())
            .timeout(Math.toIntExact(settings.timeout().toMillis()))
            .retryOptions(HttpRetryOptions.builder().attempts(1).build())
            .build();
        var client = Client.builder().apiKey(selected.apiKey()).httpOptions(http).build();
        var options = GoogleGenAiChatOptions.builder()
            .model(selected.modelConfig().getModelId())
            .maxOutputTokens(settings.output())
            .temperature(settings.temperature())
            .topP(settings.topP());
        if (schema != null && !tools) {
            options.responseMimeType("application/json").responseSchema(schema);
        }
        if (tools) {
            options.toolChoice(
                new GoogleGenAiChatOptions.ToolChoice(
                    GoogleGenAiChatOptions.ToolChoice.Mode.ANY,
                    List.of()
                )
            );
        }
        return new Lease(
            GoogleGenAiChatModel.builder()
                .genAiClient(client)
                .options(options.build())
                .observationRegistry(observations)
                .retryTemplate(new RetryTemplate(RetryPolicy.builder().maxRetries(0).build()))
                .build(),
            client
        );
    }

    private Lease chatCompletions(
        AiResolvedModel selected,
        Settings settings,
        String schema,
        boolean tools
    ) {
        var http = SpringAiOpenAiHttpClient.builder().timeout(settings.timeout());
        if (selected.provider().getProviderType() == AiModelProviderType.OPENAI) {
            LocalModelCapture.current().ifPresent(capture ->
                http.interceptor(capture.interceptor())
            );
        }
        var client = new OpenAIClientImpl(
            ClientOptions.builder()
                .httpClient(http.build())
                .apiKey(selected.apiKey().isBlank() ? "local" : selected.apiKey())
                .baseUrl(settings.base())
                .timeout(settings.timeout())
                .maxRetries(0)
                .build()
        );
        var options = OpenAiChatOptions.builder()
            .model(selected.modelConfig().getModelId())
            .temperature(settings.temperature())
            .topP(settings.topP())
            .maxRetries(0)
            .timeout(settings.timeout());
        if (selected.provider().getProviderType() == AiModelProviderType.OPENAI) {
            options.maxCompletionTokens(settings.output()).store(false);
        } else {
            options.maxTokens(settings.output());
        }
        if (schema != null && !tools) {
            options.outputSchema(schema);
        }
        if (tools) {
            options.toolChoice("required").parallelToolCalls(false).strict(true);
        }
        return new Lease(
            OpenAiChatModel.builder()
                .openAiClient(client)
                .openAiClientAsync(client.async())
                .options(options.build())
                .observationRegistry(observations)
                .build(),
            client::close
        );
    }
}

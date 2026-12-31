package com.voltcanary.aiagent.llm.adapter;

import com.voltcanary.aiagent.domain.AiModelProviderType;
import com.voltcanary.aiagent.dto.TestModelProviderResponse;
import com.voltcanary.aiagent.llm.AiResolvedModel;
import com.voltcanary.aiagent.llm.LlmPlanDraft;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class MistralAdapter implements AiModelAdapter {

    private final OpenAiCompatibleAdapter delegate;

    @Override
    public AiModelProviderType providerType() {
        return AiModelProviderType.MISTRAL;
    }

    @Override
    public TestModelProviderResponse test(AiResolvedModel model) {
        return delegate.test(model);
    }

    @Override
    public LlmPlanDraft plan(AiModelPlanRequest request) throws Exception {
        return delegate.plan(request);
    }
}

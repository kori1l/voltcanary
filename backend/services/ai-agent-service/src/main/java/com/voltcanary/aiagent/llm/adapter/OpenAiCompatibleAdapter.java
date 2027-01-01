package com.voltcanary.aiagent.llm.adapter;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.aiagent.domain.AiModelProviderType;
import java.time.Clock;
import org.springframework.stereotype.Component;

@Component
public final class OpenAiCompatibleAdapter extends SpringAiPlanAdapter {

    public OpenAiCompatibleAdapter(ObjectMapper mapper, JsonPlanParser parser, Clock clock) {
        super(mapper, parser, clock);
    }

    @Override
    public AiModelProviderType providerType() {
        return AiModelProviderType.OPENAI_COMPATIBLE;
    }
}

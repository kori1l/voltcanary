package com.voltcanary.aiagent.llm;

import com.voltcanary.aiagent.domain.AiModelConfig;
import com.voltcanary.aiagent.domain.AiModelProvider;

public record AiResolvedModel(AiModelProvider provider, AiModelConfig modelConfig, String apiKey) {}

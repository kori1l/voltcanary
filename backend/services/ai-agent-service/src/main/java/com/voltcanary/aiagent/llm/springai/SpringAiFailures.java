package com.voltcanary.aiagent.llm.springai;

import com.anthropic.errors.AnthropicServiceException;
import com.google.genai.errors.ApiException;
import com.openai.errors.OpenAIServiceException;
import org.springframework.web.client.RestClientResponseException;

/** Classify public status only; SDK messages/bodies can contain sensitive provider data. */
public final class SpringAiFailures {

    private SpringAiFailures() {}

    public static Integer status(Throwable failure) {
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            if (cause instanceof OpenAIServiceException openai) {
                return openai.statusCode();
            }
            if (cause instanceof AnthropicServiceException anthropic) {
                return anthropic.statusCode();
            }
            if (cause instanceof ApiException google) {
                return google.code();
            }
            if (cause instanceof RestClientResponseException http) {
                return http.getStatusCode().value();
            }
            if (cause == cause.getCause()) {
                break;
            }
        }
        return null;
    }
}

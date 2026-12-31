package com.voltcanary.aiagent.trace;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import okhttp3.Interceptor;
import okhttp3.MediaType;
import okhttp3.Protocol;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import okhttp3.ResponseBody;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.http.HttpStatus;

class LocalModelCaptureTest {

    @TempDir
    Path directory;

    @Test
    void capturesErrorBodyWithoutConsumingIt() throws Exception {
        var type = MediaType.get("application/json");
        String payload = "{\"model\":\"fixture\"}";
        String error = "{\"error\":{\"message\":\"rate limited\"}}";
        var request = new Request.Builder()
            .url("https://example.invalid/v1/chat/completions")
            .post(RequestBody.create(payload, type))
            .build();
        try (
            var response = new Response.Builder()
                .request(request)
                .protocol(Protocol.HTTP_1_1)
                .code(HttpStatus.TOO_MANY_REQUESTS.value())
                .message(HttpStatus.TOO_MANY_REQUESTS.getReasonPhrase())
                .body(ResponseBody.create(error, type))
                .build()
        ) {
            var chain = mock(Interceptor.Chain.class);
            when(chain.request()).thenReturn(request);
            when(chain.proceed(request)).thenReturn(response);
            UUID attempt = UUID.randomUUID();
            var observed = new LocalModelCapture(directory, attempt).interceptor().intercept(chain);

            assertThat(observed).isSameAs(response);
            assertThat(Files.readString(directory.resolve(attempt + "-request"))).isEqualTo(
                payload
            );
            assertThat(Files.readString(directory.resolve(attempt + "-response"))).isEqualTo(error);
            assertThat(Files.readString(directory.resolve(attempt + "-http_status"))).isEqualTo(
                Integer.toString(HttpStatus.TOO_MANY_REQUESTS.value())
            );
            assertThat(observed.body().string()).isEqualTo(error);
        }
    }
}

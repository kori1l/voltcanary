package com.voltcanary.common.web;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.time.Duration;
import java.util.function.Consumer;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

/** Shared bounded HTTP exchange. Route ownership, credentials and status policy belong to clients. */
final class BoundedOwnerTransport {

    private static final int READ_BUFFER_BYTES = 8192;
    private static final int OVERSIZE_PROBE_BYTES = 1;
    private static final int END_OF_STREAM = -1;
    private final RestClient client;

    BoundedOwnerTransport(RestClient.Builder builder, String baseUrl, Duration timeout) {
        var factory = new ReadFactory();
        factory.setConnectTimeout(timeout);
        factory.setReadTimeout(timeout);
        client = builder.clone().baseUrl(baseUrl).requestFactory(factory).build();
    }

    byte[] exchange(
        HttpMethod method,
        String route,
        Object[] arguments,
        String header,
        String credential,
        byte[] body,
        long deadline,
        Consumer<HttpStatusCode> statusPolicy
    ) {
        if (System.nanoTime() - deadline >= 0) {
            throw new ConfigurableOwnerReads.Failure(OwnerReadFailureCode.OWNER_SNAPSHOT_EXPIRED);
        }
        var request = client.method(method).uri(route, arguments).header(header, credential);
        if (body != null) {
            request.contentType(MediaType.APPLICATION_JSON).body(body);
        }
        return request.exchange((sent, response) -> {
            statusPolicy.accept(response.getStatusCode());
            byte[] payload = readBounded(response.getBody(), deadline);
            if (payload.length > ConfigurableOwnerReads.MAX_RESPONSE_BYTES) {
                throw new ConfigurableOwnerReads.Failure(
                    OwnerReadFailureCode.OWNER_SNAPSHOT_INVALID
                );
            }
            return payload;
        });
    }

    static byte[] readBounded(InputStream input, long deadline) throws IOException {
        var output = new ByteArrayOutputStream();
        byte[] buffer = new byte[READ_BUFFER_BYTES];
        while (output.size() <= ConfigurableOwnerReads.MAX_RESPONSE_BYTES) {
            if (System.nanoTime() - deadline >= 0) {
                throw new ConfigurableOwnerReads.Failure(
                    OwnerReadFailureCode.OWNER_SNAPSHOT_EXPIRED
                );
            }
            int count = input.read(
                buffer,
                0,
                Math.min(
                    buffer.length,
                    ConfigurableOwnerReads.MAX_RESPONSE_BYTES + OVERSIZE_PROBE_BYTES - output.size()
                )
            );
            if (count == END_OF_STREAM) {
                break;
            }
            output.write(buffer, 0, count);
        }
        return output.toByteArray();
    }

    private static final class ReadFactory extends SimpleClientHttpRequestFactory {

        @Override
        protected void prepareConnection(
            HttpURLConnection connection,
            String method
        ) throws IOException {
            super.prepareConnection(connection, method);
            connection.setInstanceFollowRedirects(false);
        }
    }
}

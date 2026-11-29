package com.voltcanary.common.web;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.time.Duration;
import java.util.function.IntConsumer;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

/** Shared bounded HTTP exchange. Route ownership, credentials and status policy belong to clients. */
final class BoundedOwnerTransport {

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
        IntConsumer statusPolicy
    ) {
        if (System.nanoTime() - deadline >= 0) throw new ConfigurableOwnerReads.Failure(
            "OWNER_SNAPSHOT_EXPIRED"
        );
        var request = client.method(method).uri(route, arguments).header(header, credential);
        if (body != null) request.contentType(MediaType.APPLICATION_JSON).body(body);
        return request.exchange((sent, response) -> {
            statusPolicy.accept(response.getStatusCode().value());
            byte[] payload = readBounded(response.getBody(), deadline);
            if (payload.length > ConfigurableOwnerReads.MAX_BYTES) {
                throw new ConfigurableOwnerReads.Failure("OWNER_SNAPSHOT_INVALID");
            }
            return payload;
        });
    }

    static byte[] readBounded(InputStream input, long deadline) throws IOException {
        var output = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        while (output.size() <= ConfigurableOwnerReads.MAX_BYTES) {
            if (System.nanoTime() - deadline >= 0) throw new ConfigurableOwnerReads.Failure(
                "OWNER_SNAPSHOT_EXPIRED"
            );
            int count = input.read(
                buffer,
                0,
                Math.min(buffer.length, ConfigurableOwnerReads.MAX_BYTES + 1 - output.size())
            );
            if (count == -1) break;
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

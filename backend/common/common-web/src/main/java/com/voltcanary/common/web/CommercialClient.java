package com.voltcanary.common.web;

import static com.voltcanary.common.web.Commercial.ROOT;

import com.voltcanary.common.web.Commercial.Decision;
import com.voltcanary.common.web.Commercial.DemoState;
import com.voltcanary.common.web.Commercial.Meter;
import com.voltcanary.common.web.Commercial.Permit;
import com.voltcanary.common.web.Commercial.Reason;
import com.voltcanary.common.web.Commercial.Recovery;
import com.voltcanary.common.web.Commercial.Request;
import com.voltcanary.common.web.Commercial.Retention;
import com.voltcanary.common.web.Commercial.Settlement;
import java.time.Duration;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/** Service-only authority. A missing or invalid response is never an approval. */
public class CommercialClient {

    private static final Duration TIMEOUT = Duration.ofSeconds(4);
    private final RestClient client;

    public CommercialClient(
        @Value("${DEVICE_SERVICE_URI:http://localhost:8082}") String base,
        @Value("${INTERNAL_SERVICE_TOKEN:dev-internal-token}") String token
    ) {
        var factory = new JdkClientHttpRequestFactory(
            java.net.http.HttpClient.newBuilder().connectTimeout(TIMEOUT).build()
        );
        factory.setReadTimeout(TIMEOUT);
        client = JacksonRestClients.builder()
            .requestFactory(factory)
            .baseUrl(base + ROOT)
            .defaultHeader("X-Internal-Service-Token", token)
            .build();
    }

    public Permit require(Request request) {
        try {
            var permit = client.post().uri("/reserve").body(request).retrieve().body(Permit.class);
            if (
                permit == null || permit.decision() == null || permit.decision().reason() == null
            ) throw unavailable(request.meter());
            if (!permit.decision().allowed()) throw new UsageDenied(permit.decision());
            if (permit.phase() == null || permit.deadline() == null) throw unavailable(
                request.meter()
            );
            return permit;
        } catch (HttpClientErrorException error) {
            if (error.getStatusCode() == HttpStatus.CONFLICT) throw conflict(request.meter());
            throw unavailable(request.meter());
        } catch (RestClientException error) {
            throw unavailable(request.meter());
        }
    }

    public Retention[] retention() {
        return client.get().uri("/retention").retrieve().body(Retention[].class);
    }

    /** An unreadable answer is a failure, never proof that the device is real. */
    public boolean demonstration(UUID account, UUID device) {
        try {
            var state = client
                .get()
                .uri("/accounts/{account}/devices/{device}/demo", account, device)
                .retrieve()
                .body(DemoState.class);
            if (state == null) throw unavailable(null);
            return state.temporary();
        } catch (RestClientException error) {
            throw unavailable(null);
        }
    }

    public void settle(Settlement result) {
        try {
            client.post().uri("/settle").body(result).retrieve().toBodilessEntity();
        } catch (RestClientException error) {
            throw unavailable(null);
        }
    }

    public static UsageDenied conflict(Meter meter) {
        return new UsageDenied(new Decision(Reason.CONFLICT, Recovery.RELOAD, meter, 0, null));
    }

    private static UsageDenied unavailable(Meter meter) {
        return new UsageDenied(
            new Decision(Reason.UNAVAILABLE, Recovery.RETRY_LATER, meter, 0, null)
        );
    }
}

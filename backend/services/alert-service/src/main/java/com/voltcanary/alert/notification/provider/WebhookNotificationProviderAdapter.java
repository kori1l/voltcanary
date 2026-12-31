package com.voltcanary.alert.notification.provider;

import com.voltcanary.alert.domain.AlertFailure;
import com.voltcanary.alert.notification.config.AlertNotificationProperties;
import com.voltcanary.alert.notification.domain.NotificationChannelType;
import com.voltcanary.common.business.failure.ApplicationFailure;
import java.net.URI;
import java.time.Duration;
import java.util.Map;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

@Component
public class WebhookNotificationProviderAdapter implements NotificationProviderAdapter {

    private final RestClient restClient;

    public WebhookNotificationProviderAdapter(
        AlertNotificationProperties properties,
        RestClient.Builder restClientBuilder
    ) {
        this.restClient = restClientBuilder.requestFactory(requestFactory(properties)).build();
    }

    @Override
    public NotificationChannelType channelType() {
        return NotificationChannelType.WEBHOOK;
    }

    @Override
    public void validateConfig(Map<String, Object> config) {
        String url = deliveryUrl(config);
        try {
            URI uri = url == null ? null : URI.create(url);
            if (
                uri != null &&
                uri.getHost() != null &&
                !uri.getHost().isBlank() &&
                ("http".equalsIgnoreCase(uri.getScheme()) ||
                    "https".equalsIgnoreCase(uri.getScheme()))
            ) {
                return;
            }
        } catch (IllegalArgumentException invalid) {
            // Use the same bounded validation error for malformed URI syntax.
        }
        throw new ApplicationFailure(
            AlertFailure.NOTIFICATION_CHANNEL_INVALID,
            "Webhook config.url must be an absolute HTTP(S) URL with a host"
        );
    }

    @Override
    public NotificationDeliveryResult deliver(NotificationDeliveryCommand command) {
        String url = deliveryUrl(command.channelConfig());
        if (url == null) {
            return NotificationDeliveryResult.permanentFailure(
                "CONFIG_MISSING_URL",
                command.channelType() + " channel requires config.url"
            );
        }
        URI uri;
        try {
            uri = URI.create(url);
        } catch (IllegalArgumentException invalid) {
            return NotificationDeliveryResult.retryableFailure(
                invalid.getClass().getSimpleName(),
                ProviderFailureText.of(invalid)
            );
        }
        try {
            HttpStatusCode status = restClient
                .post()
                .uri(uri)
                .contentType(MediaType.APPLICATION_JSON)
                .header("Idempotency-Key", command.idempotencyKey())
                .body(AlertNotificationMessage.from(command).payload())
                .retrieve()
                .toBodilessEntity()
                .getStatusCode();
            return NotificationDeliveryResult.sent("HTTP " + status.value(), null);
        } catch (RestClientResponseException exception) {
            String errorCode = "HTTP_" + exception.getStatusCode().value();
            if (exception.getStatusCode().is5xxServerError()) {
                return NotificationDeliveryResult.retryableFailure(
                    errorCode,
                    ProviderFailureText.of(exception, uri)
                );
            }
            return NotificationDeliveryResult.permanentFailure(
                errorCode,
                ProviderFailureText.of(exception, uri)
            );
        } catch (Exception exception) {
            return NotificationDeliveryResult.retryableFailure(
                exception.getClass().getSimpleName(),
                ProviderFailureText.of(exception)
            );
        }
    }

    private String deliveryUrl(Map<String, Object> config) {
        Object url = config == null ? null : config.get("url");
        if (url instanceof String value && !value.isBlank()) {
            return value.trim();
        }
        return null;
    }

    private SimpleClientHttpRequestFactory requestFactory(AlertNotificationProperties properties) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofMillis(properties.getConnectTimeoutMillis()));
        factory.setReadTimeout(Duration.ofMillis(properties.getReadTimeoutMillis()));
        return factory;
    }
}

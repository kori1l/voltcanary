package com.voltcanary.alert.notification.provider;

import java.net.URI;
import java.util.Arrays;
import java.util.stream.Stream;
import org.springframework.web.client.RestClientResponseException;

/**
 * Failure text that is stored with the attempt and shown to the user. The URL of a provider can
 * hold a bot token or a webhook secret, and exception messages and error pages can repeat it.
 */
final class ProviderFailureText {

    private static final int MAX_CHARACTERS = 500;
    private static final int MIN_SECRET_CHARACTERS = 6;
    private static final String URL_SEPARATORS = "[/?&=;:@]";

    private ProviderFailureText() {}

    /** Only the type: the message can contain the request URL. */
    static String of(Exception failure) {
        return "Provider request failed: " + failure.getClass().getSimpleName();
    }

    /** The answer of the provider, without its body when the body repeats a part of the URL. */
    static String of(RestClientResponseException failure, URI request) {
        String status = "HTTP " + failure.getStatusCode().value();
        String body = failure.getResponseBodyAsString();
        if (body.isBlank() || repeatsUrl(body, request)) {
            return status;
        }
        String text = status + ": " + body.trim();
        return text.length() <= MAX_CHARACTERS ? text : text.substring(0, MAX_CHARACTERS);
    }

    private static boolean repeatsUrl(String body, URI request) {
        return Stream.of(
            request.getRawUserInfo(),
            request.getUserInfo(),
            request.getRawPath(),
            request.getPath(),
            request.getRawQuery(),
            request.getQuery()
        )
            .filter(part -> part != null)
            .flatMap(part -> Arrays.stream(part.split(URL_SEPARATORS)))
            .filter(part -> part.length() >= MIN_SECRET_CHARACTERS)
            .anyMatch(body::contains);
    }
}

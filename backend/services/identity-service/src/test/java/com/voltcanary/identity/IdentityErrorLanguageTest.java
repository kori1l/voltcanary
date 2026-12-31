package com.voltcanary.identity;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Locale;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvFileSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.TestRestTemplate;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureTestRestTemplate;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;

@AutoConfigureTestRestTemplate
@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = {
        "spring.datasource.url=jdbc:h2:mem:error-language-test;DB_CLOSE_DELAY=-1",
        "spring.jpa.hibernate.ddl-auto=validate",
        "app.auth.login.max-attempts-per-email=100",
        "app.auth.login.max-attempts-per-ip=1000",
    }
)
class IdentityErrorLanguageTest {

    @Autowired
    private TestRestTemplate rest;

    @ParameterizedTest
    @CsvFileSource(resources = "/error-language.csv", delimiter = '|')
    void answersInTheLanguageOfTheRequest(
        String language,
        String path,
        int status,
        String code,
        String message
    ) {
        expect(language, path, status, code, message);
    }

    @Test
    void anUnknownLanguageGetsEnglishAlsoOnAHostWithAnotherLanguage() {
        Locale host = Locale.getDefault();
        Locale.setDefault(Locale.forLanguageTag("ru"));
        try {
            expect(
                "de",
                "/auth/register",
                400,
                "validation_failed",
                "password: password must contain uppercase, lowercase, digit, and special character"
            );
        } finally {
            Locale.setDefault(host);
        }
    }

    @Test
    void aRequestWithoutALanguageGetsEnglish() {
        expect(null, "/auth/login", 401, "authentication_failed", "Invalid email or password");
    }

    private void expect(String language, String path, int status, String code, String message) {
        var headers = new HttpHeaders();
        if (language != null) {
            headers.set(HttpHeaders.ACCEPT_LANGUAGE, language);
        }
        var body = Map.of("email", "nobody@example.test", "password", "onlylowercase");

        var response = rest.exchange(
            path,
            HttpMethod.POST,
            new HttpEntity<>(body, headers),
            Map.class
        );

        assertThat(response.getStatusCode().value()).isEqualTo(status);
        assertThat(response.getBody())
            .containsEntry("code", code)
            .containsEntry("message", message);
    }
}

package com.voltcanary.alert.notification.provider;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import com.voltcanary.alert.notification.config.AlertNotificationProperties;
import com.voltcanary.alert.notification.domain.NotificationAlertStatus;
import com.voltcanary.alert.notification.domain.NotificationChannelType;
import com.voltcanary.alert.notification.domain.NotificationEventType;
import com.voltcanary.alert.notification.port.AlertNotificationRequest;
import com.voltcanary.common.web.JacksonRestClients;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.mail.MailSendException;
import org.springframework.mail.javamail.JavaMailSender;

/** Bot tokens and webhook secrets are part of the URL and must not reach the attempt or the log. */
class ProviderFailureTextTest {

    private static final String SECRET = "secret-value-0123456789";
    private static final int NOT_FOUND = 404;
    /** The server of this test logs the requests that it receives. */
    private static final String TEST_SERVER_LOGGER = "com.sun.net.httpserver";

    private final Logger root = (Logger) LoggerFactory.getLogger(Logger.ROOT_LOGGER_NAME);
    private final ListAppender<ILoggingEvent> log = new ListAppender<>();
    private Level level;
    private HttpServer server;

    @BeforeEach
    void captureLog() {
        level = root.getLevel();
        root.setLevel(Level.DEBUG);
        log.start();
        root.addAppender(log);
    }

    @AfterEach
    void restore() {
        root.detachAppender(log);
        root.setLevel(level);
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    void aRefusedTelegramConnectionDoesNotExposeTheBotToken() throws IOException {
        assertSafe(telegram("http://127.0.0.1:" + closedPort()), "ResourceAccessException");
    }

    @Test
    void aRefusedWebhookConnectionDoesNotExposeTheUrl() throws IOException {
        assertSafe(webhook("http://127.0.0.1:" + closedPort()), "ResourceAccessException");
    }

    @Test
    void anInvalidUrlIsNotRepeatedInTheFailure() {
        assertSafe(telegram("http://invalid host"), "IllegalArgumentException");
        assertSafe(webhook("http://invalid host"), "IllegalArgumentException");
    }

    @Test
    void anAnswerThatRepeatsTheUrlIsNotStored() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            byte[] body = ("No page " + exchange.getRequestURI()).getBytes();
            exchange.sendResponseHeaders(NOT_FOUND, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
        String base = "http://127.0.0.1:" + server.getAddress().getPort();

        assertSafe(telegram(base), "HTTP_404");
        assertSafe(webhook(base), "HTTP_404");
    }

    @Test
    void aMailFailureStoresOnlyItsType() {
        JavaMailSender sender = mock(JavaMailSender.class);
        when(sender.createMimeMessage()).thenReturn(
            new MimeMessage(Session.getInstance(new Properties()))
        );
        doThrow(new MailSendException("smtp login " + SECRET))
            .when(sender)
            .send(any(MimeMessage.class));
        var properties = new AlertNotificationProperties();
        properties.getEmail().setFromAddress("alerts@example.com");
        ObjectProvider<JavaMailSender> provider = new ObjectProvider<>() {
            @Override
            public JavaMailSender getIfAvailable() {
                return sender;
            }
        };

        assertSafe(
            new EmailNotificationProviderAdapter(provider, properties).deliver(
                command(
                    NotificationChannelType.EMAIL,
                    Map.of("recipients", List.of("ops@example.com"))
                )
            ),
            "MailSendException"
        );
    }

    private void assertSafe(NotificationDeliveryResult result, String errorCode) {
        assertThat(result.errorCode()).isEqualTo(errorCode);
        assertThat(result.providerResponseSummary()).isNotBlank().doesNotContain(SECRET);
        assertThat(log.list)
            .filteredOn(event -> !event.getLoggerName().startsWith(TEST_SERVER_LOGGER))
            .extracting(ILoggingEvent::getFormattedMessage)
            .noneMatch(line -> line.contains(SECRET));
        assertThat(log.list)
            .filteredOn(event -> event.getThrowableProxy() != null)
            .noneMatch(event ->
                String.valueOf(event.getThrowableProxy().getMessage()).contains(SECRET)
            );
    }

    private NotificationDeliveryResult telegram(String base) {
        var properties = new AlertNotificationProperties();
        properties.getTelegram().setApiBaseUrl(base);
        properties.getTelegram().setBotToken(SECRET);
        return new TelegramNotificationProviderAdapter(
            properties,
            JacksonRestClients.builder(),
            new ObjectMapper()
        ).deliver(command(NotificationChannelType.TELEGRAM, Map.of("chatId", "-100123")));
    }

    private NotificationDeliveryResult webhook(String base) {
        return new WebhookNotificationProviderAdapter(
            new AlertNotificationProperties(),
            JacksonRestClients.builder()
        ).deliver(
            command(
                NotificationChannelType.WEBHOOK,
                Map.of("url", base + "/hooks/" + SECRET + "?key=" + SECRET)
            )
        );
    }

    private static int closedPort() throws IOException {
        try (var socket = new ServerSocket(0)) {
            return socket.getLocalPort();
        }
    }

    private static NotificationDeliveryCommand command(
        NotificationChannelType type,
        Map<String, Object> config
    ) {
        Instant now = Instant.parse("2026-09-08T10:15:00Z");
        return new NotificationDeliveryCommand(
            UUID.randomUUID(),
            UUID.randomUUID(),
            type,
            "event:channel",
            NotificationEventType.ALERT_CREATED,
            config,
            null,
            new AlertNotificationRequest(
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                null,
                "power-spike-v2",
                now,
                now,
                "input-hash",
                NotificationEventType.ALERT_CREATED,
                "POWER_SPIKE",
                "HIGH",
                NotificationAlertStatus.OPEN,
                "Power spike detected",
                "Power moved outside the expected range.",
                now,
                "event:channel"
            ),
            now
        );
    }
}

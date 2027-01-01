package com.voltcanary.aiagent.trace;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import okhttp3.Interceptor;
import okhttp3.Response;
import okio.Buffer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Opt-in local OpenAI diagnostics. Payloads never enter the journal, trace export or service logs. */
public record LocalModelCapture(Path directory, UUID attemptId) {
    private static final String ACTIVE_PROFILE_ENV = "SPRING_PROFILES_ACTIVE";
    private static final String LOCAL_PROFILE = "local";
    private static final String ACCOUNT_ENV = "VC_LOCAL_MODEL_CAPTURE_ACCOUNT";
    private static final String DIRECTORY_ENV = "VC_LOCAL_MODEL_CAPTURE_DIR";
    private static final String OWNER_DIRECTORY_PERMISSIONS = "rwx------";
    private static final long MAX_CAPTURE_BYTES = 4L * 1024 * 1024;
    private static final Logger LOG = LoggerFactory.getLogger(LocalModelCapture.class);

    public enum Part {
        REQUEST,
        RESPONSE,
        HTTP_STATUS,
        VALIDATOR_INPUT,
        VALIDATION_REJECTION,
    }

    public static Optional<LocalModelCapture> current() {
        if (!LOCAL_PROFILE.equals(System.getenv(ACTIVE_PROFILE_ENV))) {
            return Optional.empty();
        }
        String account = System.getenv(ACCOUNT_ENV);
        String directory = System.getenv(DIRECTORY_ENV);
        if (account == null || account.isBlank() || directory == null || directory.isBlank()) {
            return Optional.empty();
        }
        try {
            Path path = Path.of(directory);
            return AssistantTrace.modelAttemptForAccount(UUID.fromString(account)).map(attempt ->
                new LocalModelCapture(path, attempt)
            );
        } catch (IllegalArgumentException invalidConfiguration) {
            LOG.warn("Invalid local model capture configuration");
            return Optional.empty();
        }
    }

    public Interceptor interceptor() {
        return chain -> {
            var request = chain.request();
            var body = request.body();
            try {
                long size = body == null ? -1 : body.contentLength();
                if (body != null && !body.isOneShot() && size >= 0 && size <= MAX_CAPTURE_BYTES) {
                    var buffer = new Buffer();
                    body.writeTo(buffer);
                    write(Part.REQUEST, buffer.readByteArray());
                }
            } catch (IOException | RuntimeException failure) {
                LOG.warn("Local model request capture failed for attempt {}", attemptId);
            }

            Response response = chain.proceed(request);
            write(Part.HTTP_STATUS, Integer.toString(response.code()));
            try (var copy = response.peekBody(MAX_CAPTURE_BYTES + 1)) {
                write(Part.RESPONSE, copy.bytes());
            } catch (IOException | RuntimeException failure) {
                LOG.warn("Local model response capture failed for attempt {}", attemptId);
            }
            return response;
        };
    }

    public void write(Part part, String body) {
        write(part, body.getBytes(StandardCharsets.UTF_8));
    }

    private void write(Part part, byte[] bytes) {
        if (bytes.length > MAX_CAPTURE_BYTES) {
            LOG.warn(
                "Local model capture exceeded size limit for attempt {} ({})",
                attemptId,
                part
            );
            return;
        }
        try {
            if (directory.getFileSystem().supportedFileAttributeViews().contains("posix")) {
                Files.createDirectories(
                    directory,
                    PosixFilePermissions.asFileAttribute(
                        PosixFilePermissions.fromString(OWNER_DIRECTORY_PERMISSIONS)
                    )
                );
            } else {
                Files.createDirectories(directory);
            }
            Files.write(
                directory.resolve(attemptId + "-" + part.name().toLowerCase(Locale.ROOT)),
                bytes
            );
        } catch (IOException | RuntimeException failure) {
            LOG.warn("Local model capture write failed for attempt {} ({})", attemptId, part);
        }
    }
}

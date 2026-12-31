package com.voltcanary.alert.notification.application;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.alert.access.AlertAccessService;
import com.voltcanary.alert.access.ConfigurationAccount;
import com.voltcanary.alert.domain.AlertFailure;
import com.voltcanary.alert.notification.domain.NotificationChannel;
import com.voltcanary.alert.notification.domain.NotificationChannelType;
import com.voltcanary.alert.notification.domain.NotificationTextLimits;
import com.voltcanary.alert.notification.dto.NotificationChannelRequest;
import com.voltcanary.alert.notification.dto.NotificationChannelResponse;
import com.voltcanary.alert.notification.provider.NotificationProviderRegistry;
import com.voltcanary.alert.notification.repository.NotificationChannelRepository;
import com.voltcanary.common.business.failure.ApplicationFailure;
import com.voltcanary.common.security.OrganizationCapability;
import com.voltcanary.common.web.OrganizationAudit;
import com.voltcanary.common.web.OrganizationAudit.Action;
import com.voltcanary.common.web.OrganizationAudit.Snapshot;
import com.voltcanary.common.web.OrganizationSelection;
import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class NotificationChannelService {

    private static final TypeReference<Map<String, Object>> CONFIG_TYPE = new TypeReference<>() {};
    private static final Set<String> SECRET_KEY_PARTS = Set.of(
        "secret",
        "token",
        "password",
        "credential",
        "api_key",
        "apikey"
    );

    private final NotificationChannelRepository repository;
    private final ObjectMapper objectMapper;
    private final NotificationProviderRegistry providerRegistry;
    private final AlertAccessService access;
    private final OrganizationAudit audit;
    private final Clock clock;

    private Snapshot snapshot(NotificationChannel channel) {
        return new Snapshot(null, channel.isEnabled(), null, null, null);
    }

    private void record(
        NotificationChannel channel,
        String actor,
        Snapshot before,
        Snapshot after
    ) {
        var workspace = OrganizationSelection.current();
        if (workspace == null) {
            return;
        }
        audit.record(
            workspace,
            channel.getAccountId(),
            UUID.fromString(actor),
            channel.getId(),
            after == null ? Action.CHANNEL_DELETED : Action.CHANNEL_CHANGED,
            before,
            after
        );
    }

    @Transactional(readOnly = true)
    public List<NotificationChannelResponse> list(String userId, String accountId) {
        UUID scope = accountScope(userId, accountId);
        return repository
            .findByAccountIdOrderByCreatedAtDesc(scope)
            .stream()
            .map(this::toResponse)
            .toList();
    }

    @Transactional
    public NotificationChannelResponse create(
        String userId,
        String accountId,
        NotificationChannelRequest request
    ) {
        UUID scope = accountScope(userId, accountId);
        Instant now = clock.instant();
        NotificationChannel channel = new NotificationChannel();
        channel.setId(UUID.randomUUID());
        channel.setAccountId(scope);
        applyRequest(channel, request, true);
        channel.setCreatedAt(now);
        channel.setUpdatedAt(now);
        record(channel, userId, null, snapshot(channel));
        return toResponse(repository.save(channel));
    }

    @Transactional
    public NotificationChannelResponse update(
        UUID id,
        String userId,
        String accountId,
        NotificationChannelRequest request
    ) {
        NotificationChannel channel = loadOwned(id, userId, accountId);
        var previous = snapshot(channel);
        applyRequest(channel, request, false);
        channel.setUpdatedAt(clock.instant());
        record(channel, userId, previous, snapshot(channel));
        return toResponse(channel);
    }

    @Transactional
    public NotificationChannelResponse setEnabled(
        UUID id,
        String userId,
        String accountId,
        boolean enabled
    ) {
        NotificationChannel channel = loadOwned(id, userId, accountId);
        var previous = snapshot(channel);
        channel.setEnabled(enabled);
        channel.setUpdatedAt(clock.instant());
        record(channel, userId, previous, snapshot(channel));
        return toResponse(channel);
    }

    @Transactional
    public void delete(UUID id, String userId, String accountId) {
        var channel = loadOwned(id, userId, accountId);
        record(channel, userId, snapshot(channel), null);
        repository.delete(channel);
    }

    NotificationChannel loadOwned(UUID id, String userId, String accountId) {
        return repository
            .findByIdAndAccountId(id, accountScope(userId, accountId))
            .orElseThrow(() ->
                new ApplicationFailure(
                    AlertFailure.NOTIFICATION_CHANNEL_NOT_FOUND,
                    "Notification channel not found"
                )
            );
    }

    private void applyRequest(
        NotificationChannel channel,
        NotificationChannelRequest request,
        boolean create
    ) {
        if (request == null) {
            throw invalid("Notification channel request is required");
        }
        if (request.name() != null) {
            channel.setName(
                nonBlank(request.name(), "name", NotificationTextLimits.CHANNEL_NAME_CHARACTERS)
            );
        } else if (create) {
            throw invalid("name is required");
        }
        NotificationChannelType originalType = channel.getChannelType();
        String originalCredentials = channel.getCredentialsRef();
        if (request.channelType() != null) {
            String type = nonBlank(
                request.channelType(),
                "channelType",
                NotificationTextLimits.CHANNEL_TYPE_CHARACTERS
            );
            channel.setChannelType(
                NotificationChannelType.parse(type).orElseThrow(() ->
                    invalid("Unsupported notification channel type")
                )
            );
        } else if (create) {
            throw invalid("channelType is required");
        }
        if (request.config() != null) {
            validateConfig(channel.getChannelType(), request.config());
            channel.setConfigJson(writeConfig(request.config()));
        } else if (create) {
            validateConfig(channel.getChannelType(), Map.of());
            channel.setConfigJson("{}");
        }
        if (request.credentialsRef() != null) {
            channel.setCredentialsRef(optionalRef(request.credentialsRef()));
        }
        if (
            !create &&
            request.config() == null &&
            (originalType != channel.getChannelType() ||
                !Objects.equals(originalCredentials, channel.getCredentialsRef()))
        ) {
            var config = new LinkedHashMap<>(readConfig(channel.getConfigJson()));
            if (config.remove("configurableRuleIds") != null) {
                channel.setConfigJson(writeConfig(config));
            }
        }
        if (request.enabled() != null) {
            channel.setEnabled(request.enabled());
        } else if (create) {
            channel.setEnabled(true);
        }
    }

    UUID accountScope(String userId, String accountId) {
        return ConfigurationAccount.resolve(access, userId, OrganizationCapability.DELIVERY);
    }

    private static ApplicationFailure invalid(String diagnostic) {
        return new ApplicationFailure(AlertFailure.NOTIFICATION_CHANNEL_INVALID, diagnostic);
    }

    private String nonBlank(String value, String field, int maxLength) {
        String trimmed = value == null ? "" : value.trim();
        if (trimmed.isEmpty()) {
            throw invalid(field + " is required");
        }
        if (trimmed.length() > maxLength) {
            throw invalid(field + " is too long");
        }
        return trimmed;
    }

    private String optionalRef(String value) {
        String trimmed = value.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        if (trimmed.length() > NotificationTextLimits.CREDENTIAL_REFERENCE_CHARACTERS) {
            throw invalid("credentialsRef is too long");
        }
        return trimmed;
    }

    private void validateConfig(NotificationChannelType channelType, Map<String, Object> config) {
        validateConfigObject(config);
        if (
            config.containsKey("configurableRuleIds") &&
            (!(config.get("configurableRuleIds") instanceof List<?> rules) ||
                rules.size() > NotificationTextLimits.MAX_RULE_SUBSCRIPTIONS ||
                rules.stream().anyMatch(value -> !isRuleId(value)))
        ) {
            throw invalid("configurableRuleIds must contain canonical rule UUIDs");
        }
        providerRegistry.find(channelType).ifPresent(adapter -> adapter.validateConfig(config));
    }

    private static boolean isRuleId(Object value) {
        if (!(value instanceof String id)) {
            return false;
        }
        try {
            return UUID.fromString(id).toString().equals(id);
        } catch (IllegalArgumentException invalid) {
            return false;
        }
    }

    private void validateConfigObject(Map<String, Object> config) {
        for (Map.Entry<String, Object> entry : config.entrySet()) {
            String key = entry.getKey();
            String normalized = key.toLowerCase(Locale.ROOT);
            if (SECRET_KEY_PARTS.stream().anyMatch(normalized::contains)) {
                throw invalid(
                    "notification channel config must not contain secrets; use credentialsRef"
                );
            }
            validateConfigValue(entry.getValue());
        }
    }

    @SuppressWarnings("unchecked")
    private void validateConfigValue(Object value) {
        if (value instanceof Map<?, ?> nested) {
            validateConfigObject((Map<String, Object>) nested);
        } else if (value instanceof Iterable<?> iterable) {
            for (Object item : iterable) {
                validateConfigValue(item);
            }
        }
    }

    private String writeConfig(Map<String, Object> config) {
        try {
            return objectMapper.writeValueAsString(config);
        } catch (JsonProcessingException exception) {
            throw new ApplicationFailure(
                AlertFailure.NOTIFICATION_CHANNEL_INVALID,
                "Invalid notification channel config",
                exception
            );
        }
    }

    private Map<String, Object> readConfig(String configJson) {
        try {
            return objectMapper.readValue(
                configJson == null || configJson.isBlank() ? "{}" : configJson,
                CONFIG_TYPE
            );
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException(
                "Stored notification channel config is invalid",
                exception
            );
        }
    }

    private NotificationChannelResponse toResponse(NotificationChannel channel) {
        return new NotificationChannelResponse(
            channel.getId(),
            channel.getAccountId(),
            channel.getName(),
            channel.getChannelType(),
            readConfig(channel.getConfigJson()),
            channel.getCredentialsRef(),
            channel.isEnabled(),
            channel.getCreatedAt(),
            channel.getUpdatedAt()
        );
    }
}

package com.voltcanary.alert.notification.application;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.alert.domain.AlertFailure;
import com.voltcanary.alert.domain.AlertRule;
import com.voltcanary.alert.domain.AlertRuleReference;
import com.voltcanary.alert.domain.AlertTypeNames;
import com.voltcanary.alert.notification.domain.NotificationChannel;
import com.voltcanary.alert.notification.port.AlertNotificationRequest;
import com.voltcanary.alert.notification.repository.NotificationChannelRepository;
import com.voltcanary.alert.repository.AlertRuleRepository;
import com.voltcanary.common.business.failure.ApplicationFailure;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class RuleDestinations {

    private static final TypeReference<List<UUID>> UUID_LIST_TYPE = new TypeReference<>() {};

    private final AlertRuleRepository rules;
    private final NotificationChannelRepository channels;
    private final ObjectMapper mapper;

    /** The channels that the rule names. An empty list stands for the channels of the account. */
    public List<UUID> selectedChannelIds(AlertRule rule) {
        String value = rule.getNotificationChannelIdsJson();
        try {
            return mapper.readValue(
                value == null || value.isBlank() ? "[]" : value,
                UUID_LIST_TYPE
            );
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException(
                "Stored notification channel ids are invalid",
                exception
            );
        }
    }

    public void validate(AlertRule rule, boolean lock) {
        var ids = selectedChannelIds(rule);
        if (
            ids == null ||
            ids.stream().anyMatch(Objects::isNull) ||
            new HashSet<>(ids).size() != ids.size()
        ) {
            throw new ApplicationFailure(
                AlertFailure.RULE_DESTINATIONS_INVALID,
                "Notification channel ids must be unique"
            );
        }
        if (ids.isEmpty()) {
            return;
        }
        var owned = lock
            ? channels.lockSelected(rule.getAccountId(), ids)
            : channels.findByAccountIdAndIdIn(rule.getAccountId(), ids);
        if (owned.size() != ids.size()) {
            throw new ApplicationFailure(
                AlertFailure.RULE_DESTINATION_NOT_OWNED,
                "Notification channel is not available"
            );
        }
        if (rule.isEnabled() && owned.stream().anyMatch(channel -> !channel.isEnabled())) {
            throw new ApplicationFailure(
                AlertFailure.RULE_DESTINATION_DISABLED,
                "Notification channel is disabled"
            );
        }
    }

    private record Selection(boolean accountDefault, Set<UUID> ids) {
        private static final Selection DEFAULT = new Selection(true, Set.of());
        private static final Selection NONE = new Selection(false, Set.of());
    }

    private Selection selection(AlertNotificationRequest request) {
        var id = AlertRuleReference.storedId(request.ruleId());
        if (id.isEmpty() || AlertTypeNames.CONFIGURABLE_RULE.equals(request.alertType())) {
            return Selection.DEFAULT;
        }
        var rule = rules.findByIdAndAccountId(id.orElseThrow(), request.accountId()).orElse(null);
        if (rule == null || !rule.isEnabled()) {
            return Selection.NONE;
        }
        var ids = selectedChannelIds(rule);
        if (ids == null || ids.stream().anyMatch(Objects::isNull)) {
            return Selection.NONE;
        }
        return ids.isEmpty() ? Selection.DEFAULT : new Selection(false, Set.copyOf(ids));
    }

    public boolean stillSelected(AlertNotificationRequest request, UUID channelId) {
        var selected = selection(request);
        return selected.accountDefault() || selected.ids().contains(channelId);
    }

    public List<NotificationChannel> recipients(AlertNotificationRequest request) {
        var selected = selection(request);
        if (selected.accountDefault()) {
            return channels.findByAccountIdAndEnabledTrueOrderByCreatedAtDesc(request.accountId());
        }
        if (selected.ids().isEmpty()) {
            return List.of();
        }
        return channels
            .findByAccountIdAndIdIn(request.accountId(), List.copyOf(selected.ids()))
            .stream()
            .filter(NotificationChannel::isEnabled)
            .toList();
    }
}

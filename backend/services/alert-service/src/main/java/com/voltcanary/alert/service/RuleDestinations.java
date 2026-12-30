package com.voltcanary.alert.service;

import com.voltcanary.alert.domain.AlertRule;
import com.voltcanary.alert.domain.AlertRuleReference;
import com.voltcanary.alert.domain.AlertTypeNames;
import com.voltcanary.alert.notification.domain.NotificationChannel;
import com.voltcanary.alert.notification.port.AlertNotificationRequest;
import com.voltcanary.alert.notification.repository.NotificationChannelRepository;
import com.voltcanary.alert.repository.AlertRuleRepository;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

@Service
@RequiredArgsConstructor
public class RuleDestinations {

    private final AlertRuleRepository rules;
    private final NotificationChannelRepository channels;
    private final AlertRuleDefinition definition;

    void validate(AlertRule rule, boolean lock) {
        var ids = definition.readNotificationChannelIds(rule.getNotificationChannelIdsJson());
        if (ids == null || ids.stream().anyMatch(java.util.Objects::isNull) ||
            new HashSet<>(ids).size() != ids.size()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        if (ids.isEmpty()) return;
        var owned = lock
            ? channels.lockSelected(rule.getAccountId(), ids)
            : channels.findByAccountIdAndIdIn(rule.getAccountId(), ids);
        if (owned.size() != ids.size()) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        if (rule.isEnabled() && owned.stream().anyMatch(channel -> !channel.isEnabled())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT);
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
        if (rule == null || !rule.isEnabled()) return Selection.NONE;
        var ids = definition.readNotificationChannelIds(rule.getNotificationChannelIdsJson());
        if (ids == null || ids.stream().anyMatch(java.util.Objects::isNull)) return Selection.NONE;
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
        if (selected.ids().isEmpty()) return List.of();
        return channels.findByAccountIdAndIdIn(request.accountId(), List.copyOf(selected.ids())).stream()
            .filter(NotificationChannel::isEnabled)
            .toList();
    }
}

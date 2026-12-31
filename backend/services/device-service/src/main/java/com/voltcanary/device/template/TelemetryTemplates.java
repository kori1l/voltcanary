package com.voltcanary.device.template;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.common.events.device.DataSourceProtocol;
import com.voltcanary.common.events.device.DataSourceType;
import com.voltcanary.common.events.telemetry.TelemetryFieldPolicy;
import com.voltcanary.device.domain.DeviceFailure;
import com.voltcanary.device.dto.DataSourceRequest;
import com.voltcanary.device.security.AuthenticatedUser;
import com.voltcanary.device.service.DataSourceService;
import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class TelemetryTemplates {

    private static final int MAX_TEMPLATE_NAME_LENGTH = 80;
    private static final int MAX_TEMPLATES = 50;
    private static final int MAX_DEVICE_TYPE_CODE_LENGTH = 64;
    private static final int INITIAL_TEMPLATE_VERSION = 1;
    private static final String TEMPLATE_REFERENCE_KEY = "telemetryTemplateId";
    private static final Pattern DEVICE_TYPE_CODE = Pattern.compile(
        "[A-Z_]{1," + MAX_DEVICE_TYPE_CODE_LENGTH + "}"
    );
    private static final int MAX_ASSIGNMENT_TARGETS = 500;
    private static final int TARGET_SCAN_ROWS = MAX_ASSIGNMENT_TARGETS + 1;

    public record Template(
        UUID id,
        String name,
        String deviceType,
        int version,
        TelemetryFieldPolicy policy
    ) {}

    public record Edit(
        String name,
        String deviceType,
        Integer version,
        TelemetryFieldPolicy policy
    ) {}

    public record Target(UUID deviceId, UUID sourceId) {}

    public record Assignment(UUID templateId, List<Target> targets, String deviceType) {}

    private final TelemetryTemplateRepository templates;
    private final ObjectMapper mapper;
    private final DataSourceService sources;
    private final Clock clock;

    public List<Template> list(AuthenticatedUser user) {
        return templates.findByOwner(user.id());
    }

    public Template owned(AuthenticatedUser user, UUID id) {
        return list(user)
            .stream()
            .filter(template -> template.id().equals(id))
            .findFirst()
            .orElseThrow(() ->
                DeviceFailure.TELEMETRY_TEMPLATE_NOT_FOUND.because("Telemetry template not found")
            );
    }

    @Transactional
    public Template save(AuthenticatedUser user, UUID id, Edit edit) {
        if (
            edit == null ||
            edit.name() == null ||
            edit.name().isBlank() ||
            edit.name().length() > MAX_TEMPLATE_NAME_LENGTH ||
            edit.policy() == null ||
            (edit.deviceType() != null && !DEVICE_TYPE_CODE.matcher(edit.deviceType()).matches())
        ) {
            throw DeviceFailure.TELEMETRY_TEMPLATE_INVALID.because("Invalid template");
        }
        id = id == null ? insert(user, edit) : update(user, id, edit);
        Template saved = owned(user, id);
        List<Target> assigned = templates.findTargets(user.id(), null, id, TARGET_SCAN_ROWS);
        if (assigned.size() > MAX_ASSIGNMENT_TARGETS) {
            throw DeviceFailure.TELEMETRY_TEMPLATE_TARGETS_INVALID.because(
                "A shared template supports at most five hundred sources"
            );
        }
        for (Target target : assigned) {
            var source = sources.get(user, target.deviceId(), target.sourceId());
            if (
                source.mapping() != null &&
                id.toString().equals(source.mapping().get(TEMPLATE_REFERENCE_KEY))
            ) {
                apply(user, target, saved);
            }
        }
        return saved;
    }

    private UUID insert(AuthenticatedUser user, Edit edit) {
        if (list(user).size() >= MAX_TEMPLATES) {
            throw DeviceFailure.TELEMETRY_TEMPLATE_LIMIT_REACHED.because("At most fifty templates");
        }
        UUID id = UUID.randomUUID();
        templates.insert(user.id(), edited(id, edit, INITIAL_TEMPLATE_VERSION), clock.instant());
        return id;
    }

    private UUID update(AuthenticatedUser user, UUID id, Edit edit) {
        Template old = owned(user, id);
        if (
            edit.version() == null ||
            edit.version() != old.version() ||
            !templates.update(user.id(), edited(id, edit, old.version()), clock.instant())
        ) {
            throw DeviceFailure.TELEMETRY_TEMPLATE_CHANGED.because("Template changed; reload");
        }
        return id;
    }

    private static Template edited(UUID id, Edit edit, int version) {
        return new Template(id, edit.name().trim(), edit.deviceType(), version, edit.policy());
    }

    @Transactional
    public int assign(AuthenticatedUser user, Assignment request) {
        Template template = request.templateId() == null ? null : owned(user, request.templateId());
        if (
            request.deviceType() != null &&
            !DEVICE_TYPE_CODE.matcher(request.deviceType()).matches()
        ) {
            throw DeviceFailure.TELEMETRY_TEMPLATE_INVALID.because("Invalid device type");
        }
        List<Target> targets =
            request.deviceType() == null
                ? request.targets()
                : templates.findTargets(user.id(), request.deviceType(), null, TARGET_SCAN_ROWS);
        if (targets == null || targets.isEmpty() || targets.size() > MAX_ASSIGNMENT_TARGETS) {
            throw DeviceFailure.TELEMETRY_TEMPLATE_TARGETS_INVALID.because(
                "Select one to five hundred sources"
            );
        }
        for (Target target : targets) {
            sources.get(user, target.deviceId(), target.sourceId());
        }
        for (Target target : targets) {
            apply(user, target, template);
        }
        return targets.size();
    }

    private void apply(AuthenticatedUser user, Target target, Template template) {
        var source = sources.get(user, target.deviceId(), target.sourceId());
        Map<String, Object> mapping = new LinkedHashMap<>(
            source.mapping() == null ? Map.of() : source.mapping()
        );
        mapping.remove(TEMPLATE_REFERENCE_KEY);
        mapping.remove(TelemetryFieldPolicy.CONFIGURATION_KEY);
        if (template != null) {
            mapping.put(TEMPLATE_REFERENCE_KEY, template.id().toString());
            mapping.put(
                TelemetryFieldPolicy.CONFIGURATION_KEY,
                mapper.convertValue(template.policy(), Map.class)
            );
        }
        sources.update(
            user,
            target.deviceId(),
            target.sourceId(),
            new DataSourceRequest(
                DataSourceType.valueOf(source.sourceType()),
                DataSourceProtocol.valueOf(source.protocol()),
                source.externalId(),
                mapping,
                source.adapterConfig(),
                source.credentialReferences(),
                source.homeRegion()
            )
        );
    }
}

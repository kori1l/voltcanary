package com.voltcanary.aiagent.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.voltcanary.aiagent.i18n.AssistantMessages;
import com.voltcanary.aiagent.orchestration.contract.AssistantProtocol.BindingLiteral;
import com.voltcanary.aiagent.orchestration.contract.AssistantProtocol.Question;
import com.voltcanary.aiagent.orchestration.contract.AssistantProtocol.QuestionChoicesItem;
import com.voltcanary.aiagent.orchestration.plan.OrchestrationPorts;
import com.voltcanary.aiagent.port.PrimaryDeviceReads;
import com.voltcanary.aiagent.trace.AssistantTrace;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import org.springframework.web.server.ResponseStatusException;

/**
 * Names device choices from the owner's current records. The model sees opaque references, so its
 * own labels cannot tell two devices with the same name apart.
 */
@RequiredArgsConstructor
public final class DeviceQuestionChoices implements OrchestrationPorts.QuestionChoices {

    private static final String DEVICE_FIELD = "deviceId";
    private static final String DEVICES_FIELD = "deviceIds";
    private static final int SINGLE_BINDING = 1;
    private static final int SINGLE_DEVICE = 1;
    private static final int UNIQUE_NAME_COUNT = 1;
    /** Limit of question.choices[].label in the assistant protocol. */
    private static final int MAX_LABEL_CHARACTERS = 255;
    private static final int SHORT_IDENTIFIER_CHARACTERS = 8;
    private static final String DETAIL_SEPARATOR = ", ";

    private record Device(UUID id, String name, String model, UUID locationId) {}

    private final PrimaryDeviceReads devices;

    @Override
    public Question present(Question question, OrchestrationPorts.Session session) {
        if (question.choices() == null || question.choices().isEmpty()) return question;
        var targets = question.choices().stream().map(DeviceQuestionChoices::target).toList();
        var ids = targets.stream().filter(Objects::nonNull).distinct().toList();
        if (ids.isEmpty()) return question;
        Map<UUID, String> labels;
        try {
            labels = labels(ids, session.authorization());
        } catch (ResponseStatusException unavailable) {
            // The question is still answerable with the proposed labels.
            AssistantTrace.event(
                "SELECTION",
                "OBSERVED",
                "QUESTION_DEVICE_LABELS_UNAVAILABLE",
                Map.of("devices", ids.size())
            );
            return question;
        }
        var choices = new ArrayList<QuestionChoicesItem>();
        for (int index = 0; index < targets.size(); index++) {
            var choice = question.choices().get(index);
            var label = targets.get(index) == null ? null : labels.get(targets.get(index));
            choices.add(
                label == null ? choice : new QuestionChoicesItem(label, choice.bindings())
            );
        }
        return new Question(question.text(), question.missingFields(), List.copyOf(choices));
    }

    /** The device a choice stands for, or null when it means anything more than one device. */
    private static UUID target(QuestionChoicesItem choice) {
        if (choice.bindings().size() != SINGLE_BINDING) return null;
        var input = choice.bindings().getFirst();
        if (!(input.binding() instanceof BindingLiteral literal)) return null;
        JsonNode value = literal.value();
        if (
            DEVICES_FIELD.equals(input.field()) && value.size() == SINGLE_DEVICE
        ) value = value.get(0);
        else if (!DEVICE_FIELD.equals(input.field())) return null;
        try {
            return UUID.fromString(value.asText());
        } catch (IllegalArgumentException notADevice) {
            return null;
        }
    }

    private Map<UUID, String> labels(List<UUID> ids, String authorization) {
        var found = new ArrayList<Device>();
        for (var id : ids) {
            var device = devices.device(id, authorization);
            String name = device.path("name").asText().strip();
            if (name.isEmpty()) continue;
            found.add(new Device(id, name, model(device), location(device)));
        }
        var labels = new LinkedHashMap<UUID, String>();
        found
            .stream()
            .collect(
                Collectors.groupingBy(
                    device -> device.name().toLowerCase(Locale.ROOT),
                    LinkedHashMap::new,
                    Collectors.toList()
                )
            )
            .values()
            .forEach(namesakes -> {
                if (namesakes.size() == UNIQUE_NAME_COUNT) labels.put(
                    namesakes.getFirst().id(),
                    limited(namesakes.getFirst().name(), "")
                );
                else labels.putAll(distinguished(namesakes, authorization));
            });
        return labels;
    }

    /** Only facts that differ are shown; the identifier is the last resort. */
    private Map<UUID, String> distinguished(List<Device> namesakes, String authorization) {
        var models = new LinkedHashMap<UUID, String>();
        var locations = new LinkedHashMap<UUID, String>();
        for (var device : namesakes) {
            models.put(device.id(), device.model());
            locations.put(device.id(), locationName(device.locationId(), authorization));
        }
        var facts = Stream.of(models, locations)
            .filter(fact -> fact.values().stream().distinct().count() > UNIQUE_NAME_COUNT)
            .toList();
        var details = new LinkedHashMap<UUID, String>();
        for (var device : namesakes)
            details.put(
                device.id(),
                facts
                    .stream()
                    .map(fact -> fact.get(device.id()))
                    .filter(value -> !value.isEmpty())
                    .collect(Collectors.joining(DETAIL_SEPARATOR))
            );
        var repeated = details
            .values()
            .stream()
            .collect(Collectors.groupingBy(value -> value, Collectors.counting()));
        var labels = new LinkedHashMap<UUID, String>();
        for (var device : namesakes) {
            String detail = details.get(device.id());
            if (detail.isEmpty() || repeated.get(detail) > UNIQUE_NAME_COUNT) {
                String identifier = AssistantMessages.QUESTION_DEVICE_IDENTIFIER.text().formatted(
                    device.id().toString().substring(0, SHORT_IDENTIFIER_CHARACTERS)
                );
                detail = detail.isEmpty() ? identifier : detail + DETAIL_SEPARATOR + identifier;
            }
            labels.put(
                device.id(),
                limited(
                    device.name(),
                    AssistantMessages.QUESTION_DEVICE_DETAIL.text().formatted(detail)
                )
            );
        }
        return labels;
    }

    /** The distinguishing part survives; a long name is shortened instead. */
    private static String limited(String name, String detail) {
        if (name.length() + detail.length() <= MAX_LABEL_CHARACTERS) return name + detail;
        int room = Math.max(0, MAX_LABEL_CHARACTERS - detail.length());
        String label = name.substring(0, Math.min(name.length(), room)) + detail;
        return label.substring(label.length() - Math.min(label.length(), MAX_LABEL_CHARACTERS));
    }

    private String locationName(UUID locationId, String authorization) {
        if (locationId == null) return "";
        try {
            return devices.location(locationId, authorization).path("name").asText().strip();
        } catch (ResponseStatusException unavailable) {
            return "";
        }
    }

    private static String model(JsonNode device) {
        return Stream.of(device.path("manufacturer"), device.path("model"))
            .filter(JsonNode::isTextual)
            .map(value -> value.asText().strip())
            .filter(value -> !value.isEmpty())
            .collect(Collectors.joining(" "));
    }

    private static UUID location(JsonNode device) {
        var value = device.path("locationId");
        return value.isTextual() ? UUID.fromString(value.asText()) : null;
    }
}

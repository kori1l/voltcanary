package com.voltcanary.analytics.vcl.adapter;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockingDetails;
import static org.mockito.Mockito.withSettings;

import com.fasterxml.jackson.databind.JsonNode;
import com.voltcanary.analytics.vcl.KeyedStateStore;
import com.voltcanary.analytics.vcl.ScalarValue;
import com.voltcanary.vcl.VclException;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.mockito.invocation.DescribedInvocation;
import org.mockito.invocation.InvocationOnMock;

/** Ordered text of every collaborator call with its arguments and stored payloads. */
final class CallTranscript {

    private static final String SCENARIO = "# ";
    private static final long NO_PREFIX = 0;
    private final List<String> lines = new ArrayList<>();
    private final Map<Object, String> names = new HashMap<>();

    /** Writes this value and everything equal to it as the name. */
    void name(Object value, String name) {
        names.put(value, name);
    }

    <T> T collaborator(Class<T> type, String name) {
        return mock(
            type,
            withSettings()
                .name(name)
                .invocationListeners(report -> record(name, report.getInvocation()))
        );
    }

    /** Runs the action and keeps only the calls it made. */
    String of(Runnable action) {
        lines.clear();
        try {
            action.run();
            lines.add("returned");
        } catch (VclException failure) {
            lines.add("failed " + failure.code());
        }
        return String.join("\n", lines);
    }

    /** The recorded transcripts by scenario name, from a resource with one heading each. */
    static Map<String, String> recorded(String resource) throws IOException {
        var transcripts = new LinkedHashMap<String, String>();
        try (var stream = CallTranscript.class.getResourceAsStream(resource)) {
            var text = new String(stream.readAllBytes(), StandardCharsets.UTF_8).replace("\r", "");
            for (var part : text.split("(?m)^" + SCENARIO)) {
                if (part.isBlank()) {
                    continue;
                }
                int end = part.indexOf('\n');
                transcripts.put(part.substring(0, end), part.substring(end + 1).strip());
            }
        }
        return transcripts;
    }

    private void record(String name, DescribedInvocation described) {
        var call = (InvocationOnMock) described;
        if (RuleSnapshotMock.isPreparation(call.getMethod().getReturnType())) {
            return;
        }
        note(name + "." + call.getMethod().getName(), call.getArguments());
    }

    /** Records a call that has no mock, such as one to a static schedule. */
    void note(String name, Object... values) {
        var arguments = Arrays.stream(values).map(this::text).collect(Collectors.joining(", "));
        lines.add(name + "(" + arguments + ")");
    }

    private String text(Object value) {
        if (value == null) {
            return "null";
        }
        if (value.getClass().isSynthetic() || value.getClass().isHidden()) {
            return "<function>";
        }
        if (mockingDetails(value).isMock()) {
            return mockingDetails(value).getMockCreationSettings().getMockName().toString();
        }
        if (names.containsKey(value)) {
            return names.get(value);
        }
        if (value instanceof UUID id && id.getMostSignificantBits() == NO_PREFIX) {
            return "#" + id.getLeastSignificantBits();
        }
        if (value instanceof ScalarValue scalar) {
            return scalar.status() + "/" + scalar.reason() + "/" + scalar.literal();
        }
        if (value instanceof KeyedStateStore.State state) {
            return state.payload();
        }
        if (value instanceof JsonNode json) {
            return json.toString();
        }
        if (value instanceof List<?> list) {
            return list
                .stream()
                .map(this::text)
                .collect(Collectors.joining(", ", "[", "]"));
        }
        if (value instanceof Record item) {
            return components(item);
        }
        return value.toString();
    }

    private String components(Record item) {
        return Arrays.stream(item.getClass().getRecordComponents())
            .map(component -> {
                try {
                    component.getAccessor().setAccessible(true);
                    return text(component.getAccessor().invoke(item));
                } catch (ReflectiveOperationException failure) {
                    throw new IllegalStateException(failure);
                }
            })
            .collect(Collectors.joining(", ", item.getClass().getSimpleName() + "(", ")"));
    }
}

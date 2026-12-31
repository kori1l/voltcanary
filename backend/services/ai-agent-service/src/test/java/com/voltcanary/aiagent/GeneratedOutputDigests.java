package com.voltcanary.aiagent;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.voltcanary.aiagent.orchestration.contract.SkillRegistry;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.TreeMap;
import java.util.regex.Pattern;

/**
 * Compares generated prompts, schemas and journals with the digests in
 * golden/generated-output.properties. The full text of each entry is written to target/golden, so
 * a changed digest can be explained by comparing that file with the one from the earlier commit.
 */
public final class GeneratedOutputDigests {

    public static final String FIXED_ID_PREFIX = "00000000-0000-0000-0000-";
    private static final String DIGESTS = "/golden/generated-output.properties";
    private static final Path TEXTS = Path.of("target", "golden");
    private static final Pattern RANDOM_ID = Pattern.compile(
        "(?!" +
            FIXED_ID_PREFIX +
            ")[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}" +
            // The random namespace of a dashboard data reference, for example d1_speed_<namespace>.
            "|(?<=_)[0-9a-z]{13}(?=\")"
    );
    private static final ObjectMapper ORDERED = new ObjectMapper()
        .findAndRegisterModules()
        .enable(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS)
        .disable(SerializationFeature.FAIL_ON_EMPTY_BEANS);

    private GeneratedOutputDigests() {}

    /**
     * JSON with sorted keys and sorted required fields: the order of immutable maps and sets differs
     * between two runs of the JVM.
     */
    public static String canonical(Object value) {
        try {
            var plain = ORDERED.convertValue(value, Object.class);
            sortRequiredFields(plain);
            return ORDERED.writeValueAsString(plain);
        } catch (IOException invalid) {
            throw new IllegalArgumentException(invalid);
        }
    }

    private static void sortRequiredFields(Object value) {
        if (value instanceof Map<?, ?> object) {
            if (
                object.get("required") instanceof List<?> fields &&
                fields.stream().allMatch(String.class::isInstance)
            ) fields.sort(null);
            object.values().forEach(GeneratedOutputDigests::sortRequiredFields);
        } else if (value instanceof List<?> items) {
            items.forEach(GeneratedOutputDigests::sortRequiredFields);
        }
    }

    /** Replaces generated ids by their order of appearance and keeps the ids of the fixture. */
    public static String withoutRandomIds(String text) {
        var names = new TreeMap<String, String>();
        return RANDOM_ID.matcher(text).replaceAll(match ->
            names.computeIfAbsent(match.group(), id -> "generated-id-" + names.size())
        );
    }

    public static void verify(String group, Map<String, String> texts) throws IOException {
        var expected = new TreeMap<String, String>();
        var recorded = new Properties();
        try (var input = GeneratedOutputDigests.class.getResourceAsStream(DIGESTS)) {
            recorded.load(input);
        }
        recorded.forEach((name, digest) -> {
            if (name.toString().startsWith(group + ".")) expected.put(
                name.toString(),
                digest.toString()
            );
        });
        var actual = new TreeMap<String, String>();
        Files.createDirectories(TEXTS);
        for (var text : texts.entrySet()) {
            String name = group + "." + text.getKey();
            actual.put(name, SkillRegistry.digest(text.getValue()));
            Files.writeString(
                TEXTS.resolve(name + ".txt"),
                text.getValue(),
                StandardCharsets.UTF_8
            );
        }
        assertThat(actual).isEqualTo(expected);
    }
}

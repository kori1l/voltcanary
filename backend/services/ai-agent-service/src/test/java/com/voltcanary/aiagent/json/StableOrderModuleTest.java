package com.voltcanary.aiagent.json;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.jackson2.autoconfigure.Jackson2AutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

class StableOrderModuleTest {

    private final ObjectMapper mapper = new ObjectMapper().registerModule(new StableOrderModule());

    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    private record Fields(Map<String, Object> values, Set<String> names) {}

    @Test
    void sortsMapsAndSetsWithoutADefinedOrder() throws Exception {
        var nested = Map.of("d", 1, "a", 2, "c", 3, "b", Set.of("z", "x", "y"));

        assertThat(
            mapper.writeValueAsString(new Fields(Map.of("k", nested), Set.of("2", "1", "3")))
        ).isEqualTo(
            """
            {"values":{"k":{"a":2,"b":["x","y","z"],"c":3,"d":1}},"names":["1","2","3"]}"""
        );
        assertThat(mapper.valueToTree(nested).toString()).isEqualTo(
            """
            {"a":2,"b":["x","y","z"],"c":3,"d":1}"""
        );
    }

    @Test
    void keepsADefinedOrder() throws Exception {
        var ordered = new LinkedHashMap<String, Object>();
        ordered.put("type", "object");
        ordered.put("properties", StableOrder.set("name", "id"));
        ordered.put("items", List.of("b", "a"));

        assertThat(mapper.writeValueAsString(ordered)).isEqualTo(
            """
            {"type":"object","properties":["name","id"],"items":["b","a"]}"""
        );
    }

    @Test
    void writesEnumsKeysOfMixedTypesAndEmptyValues() throws Exception {
        var mixed = new HashMap<Object, Object>();
        mixed.put("b", 1);
        mixed.put(new UUID(0, 1), null);

        assertThat(
            mapper.writeValueAsString(EnumSet.of(TimeUnit.SECONDS, TimeUnit.NANOSECONDS))
        ).isEqualTo("[\"NANOSECONDS\",\"SECONDS\"]");
        assertThat(mapper.writeValueAsString(mixed)).isEqualTo(
            """
            {"00000000-0000-0000-0000-000000000001":null,"b":1}"""
        );
        assertThat(mapper.writeValueAsString(new Fields(Map.of(), Set.of()))).isEqualTo("{}");
    }

    @Test
    void applicationMapperUsesTheModule() {
        new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(Jackson2AutoConfiguration.class))
            .withBean(StableOrderModule.class)
            .run(context ->
                assertThat(
                    context.getBean(ObjectMapper.class).writeValueAsString(Set.of("c", "a", "b"))
                ).isEqualTo("[\"a\",\"b\",\"c\"]")
            );
    }
}

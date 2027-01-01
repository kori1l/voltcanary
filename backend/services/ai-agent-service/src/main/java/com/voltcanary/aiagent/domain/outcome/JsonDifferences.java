package com.voltcanary.aiagent.domain.outcome;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;

/**
 * Canonical comparison. Object key order and numeric representation are irrelevant. Array order and the
 * difference between an absent field and an explicit null are meaningful.
 */
final class JsonDifferences {

    record Difference(List<String> path, JsonNode before, JsonNode after) {}

    private JsonDifferences() {}

    /** Deepest differing object fields. An array is one value and is reported as a whole. */
    static List<Difference> between(JsonNode before, JsonNode after) {
        var result = new ArrayList<Difference>();
        collect(List.of(), before, after, result);
        return result;
    }

    static boolean same(JsonNode before, JsonNode after) {
        if (before.isNumber() && after.isNumber()) {
            return before.decimalValue().compareTo(after.decimalValue()) == 0;
        }
        if (before.isArray() && after.isArray()) {
            if (before.size() != after.size()) {
                return false;
            }
            for (int index = 0; index < before.size(); index++) {
                if (!same(before.get(index), after.get(index))) {
                    return false;
                }
            }
            return true;
        }
        if (before.isObject() && after.isObject()) {
            return between(before, after).isEmpty();
        }
        return before.equals(after);
    }

    static JsonNode at(JsonNode node, List<String> path) {
        for (String segment : path) {
            node = node.path(segment);
        }
        return node;
    }

    static boolean startsWith(List<String> path, List<String> prefix) {
        return path.size() >= prefix.size() && path.subList(0, prefix.size()).equals(prefix);
    }

    private static void collect(
        List<String> path,
        JsonNode before,
        JsonNode after,
        List<Difference> result
    ) {
        if (!before.isObject() || !after.isObject()) {
            if (!same(before, after)) {
                result.add(new Difference(path, before, after));
            }
            return;
        }
        var fields = new TreeSet<String>();
        before.fieldNames().forEachRemaining(fields::add);
        after.fieldNames().forEachRemaining(fields::add);
        for (String field : fields) {
            var child = new ArrayList<>(path);
            child.add(field);
            collect(List.copyOf(child), before.path(field), after.path(field), result);
        }
    }
}

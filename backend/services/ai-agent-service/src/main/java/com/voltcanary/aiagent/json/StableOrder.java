package com.voltcanary.aiagent.json;

import java.util.Collections;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.SequencedMap;
import java.util.SequencedSet;
import java.util.Set;

/**
 * The order of map keys and set elements in prompts, schemas and digests. Maps and sets of
 * {@code Map.of}, {@code Set.of} and their {@code copyOf} have another order in each run of the
 * JVM. They are sorted here; a collection that defines its own order keeps it.
 */
public final class StableOrder {

    private StableOrder() {}

    /** A set that keeps the order in which its elements are listed. */
    @SafeVarargs
    public static <T> SequencedSet<T> set(T... elements) {
        return Collections.unmodifiableSequencedSet(new LinkedHashSet<>(List.of(elements)));
    }

    public static <K, V> Map<K, V> of(Map<K, V> values) {
        if (values instanceof SequencedMap<?, ?> || values instanceof EnumMap<?, ?>) {
            return values;
        }
        var ordered = new LinkedHashMap<K, V>();
        for (K key : sorted(values.keySet())) {
            ordered.put(key, values.get(key));
        }
        return ordered;
    }

    /** A copy for changes. A plain copy would keep the random order of an unordered source. */
    public static <K, V> LinkedHashMap<K, V> copy(Map<? extends K, ? extends V> values) {
        return new LinkedHashMap<>(of(values));
    }

    public static <T> Set<T> of(Set<T> values) {
        return values instanceof SequencedSet<?> || values instanceof EnumSet<?>
            ? values
            : new LinkedHashSet<>(sorted(values));
    }

    private static <T> List<T> sorted(Set<T> values) {
        return values.stream().sorted(comparator(values)).toList();
    }

    @SuppressWarnings("unchecked")
    private static <T> Comparator<T> comparator(Set<T> values) {
        boolean natural =
            values.stream().allMatch(Comparable.class::isInstance) &&
            values.stream().map(Object::getClass).distinct().count() <= 1;
        return natural
            ? (Comparator<T>) Comparator.naturalOrder()
            : Comparator.comparing(String::valueOf);
    }
}

package com.voltcanary.analytics.service;

import com.voltcanary.analytics.domain.MlDatasetVersion;
import com.voltcanary.analytics.domain.MlTrainingSplitStrategy;
import com.voltcanary.analytics.json.PlainJson;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;

/** Stable partitions of observations, keeping devices/timestamps together as requested. */
public final class MlFeaturePartitions {

    private static final double DEFAULT_TRAIN_RATIO = 0.7;
    private static final double DEFAULT_HOLDOUT_RATIO = 0.15;
    private static final long DEFAULT_SPLIT_SEED = 42;
    private static final double SPLIT_SUM_TOLERANCE = 0.000001;
    private static final int UNUSED_HASH_BITS = 11;
    private static final double HASH_UNIT_INTERVAL_SCALE = 0x1.0p-53;

    private MlFeaturePartitions() {}

    public static <T> Map<UUID, String> assign(
        MlDatasetVersion dataset,
        List<T> rows,
        Function<T, UUID> id,
        Function<T, Instant> timestamp,
        Function<T, String> device
    ) {
        double train = DEFAULT_TRAIN_RATIO,
            validation = DEFAULT_HOLDOUT_RATIO;
        long seed = DEFAULT_SPLIT_SEED;
        try {
            if (dataset.getSplitConfigJson() != null && !dataset.getSplitConfigJson().isBlank()) {
                var config = PlainJson.MAPPER.readTree(dataset.getSplitConfigJson());
                train = config.path("train").asDouble(DEFAULT_TRAIN_RATIO);
                validation = config.path("validation").asDouble(DEFAULT_HOLDOUT_RATIO);
                double test = config.path("test").asDouble(DEFAULT_HOLDOUT_RATIO);
                if (
                    !Double.isFinite(train + validation + test) ||
                    train <= 0 ||
                    validation < 0 ||
                    test < 0 ||
                    Math.abs(train + validation + test - 1) > SPLIT_SUM_TOLERANCE
                ) {
                    throw new IllegalArgumentException("Invalid dataset split weights");
                }
                seed = config.path("seed").asLong(DEFAULT_SPLIT_SEED);
            }
        } catch (IOException invalid) {
            throw new IllegalArgumentException("Invalid dataset split configuration", invalid);
        }
        var strategy =
            dataset.getSplitStrategy() == null
                ? MlTrainingSplitStrategy.TIME_BASED
                : dataset.getSplitStrategy();
        var times = rows.stream().map(timestamp).distinct().sorted().toList();
        Map<Instant, Integer> ranks = new HashMap<>();
        for (int index = 0; index < times.size(); index++) {
            ranks.put(times.get(index), index);
        }
        Map<UUID, String> assignments = new HashMap<>();
        for (T row : rows) {
            String entity = device.apply(row);
            double fraction = switch (strategy) {
                case TIME_BASED -> (double) ranks.get(timestamp.apply(row)) / times.size();
                case DEVICE_BASED -> bucket(seed + "|" + entity);
                case RANDOM -> bucket(seed + "|" + entity + "|" + timestamp.apply(row));
            };
            assignments.put(
                id.apply(row),
                fraction < train ? "TRAIN" : fraction < train + validation ? "VALIDATION" : "TEST"
            );
        }
        return assignments;
    }

    private static double bucket(String key) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(
                key.getBytes(StandardCharsets.UTF_8)
            );
            long value = ByteBuffer.wrap(digest).getLong() >>> UNUSED_HASH_BITS;
            return value * HASH_UNIT_INTERVAL_SCALE;
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }
}

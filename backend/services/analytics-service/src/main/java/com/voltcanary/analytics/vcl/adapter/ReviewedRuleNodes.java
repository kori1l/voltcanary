package com.voltcanary.analytics.vcl.adapter;

import com.fasterxml.jackson.databind.JsonNode;
import com.voltcanary.vcl.VclException;
import com.voltcanary.vcl.VclGraphMethod;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Stream;

/** The nodes of a reviewed rule graph that decide which operator reads its journal. */
record ReviewedRuleNodes(
    UUID policy,
    String aggregate,
    String session,
    boolean zone,
    String absence,
    String sustained,
    String interval
) {
    static final String UNSUPPORTED = "WINDOW_GRAPH_UNSUPPORTED";

    /** A rule has exactly one journal operator and one evidence policy. */
    static ReviewedRuleNodes of(JsonNode graph) {
        UUID policy = null;
        String aggregate = null;
        String session = null;
        String absence = null;
        String sustained = null;
        String interval = null;
        boolean zone = false;
        for (var node : graph) {
            String id = node.path("id").textValue();
            switch (VclGraphMethod.parse(node.path("method"), "")) {
                case EMIT_ALERT -> policy = WorkerRuleCompilationSnapshots.uuid(
                    node.at("/config/evidencePolicyId").textValue()
                );
                case WINDOW_AGGREGATE -> aggregate = id;
                case INTERVAL_UNION_WINDOW -> interval = only(
                    interval,
                    id,
                    "EVALUATOR_PROFILE_UNAVAILABLE"
                );
                case SUSTAINED -> sustained = only(sustained, id, "EVALUATOR_PROFILE_UNAVAILABLE");
                case ABSENT_WITHIN -> absence = only(absence, id, "SESSION_PROFILE_UNAVAILABLE");
                case WINDOW_SESSION -> session = only(session, id, "SESSION_PROFILE_UNAVAILABLE");
                case ZONE_SESSION -> {
                    session = only(session, id, "SESSION_PROFILE_UNAVAILABLE");
                    zone = true;
                }
                default -> {
                }
            }
        }
        long operators = Stream.of(aggregate, session, sustained, interval)
            .filter(Objects::nonNull)
            .count();
        if (policy == null || operators != 1) {
            throw new VclException(UNSUPPORTED, "");
        }
        return new ReviewedRuleNodes(
            policy,
            aggregate,
            session,
            zone,
            absence,
            sustained,
            interval
        );
    }

    /** Only these operators can read reference datasets. */
    boolean windowed() {
        return interval != null || aggregate != null;
    }

    private static String only(String earlier, String id, String failure) {
        if (earlier != null) {
            throw new VclException(failure, "");
        }
        return id;
    }
}

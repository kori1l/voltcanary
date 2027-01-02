package com.voltcanary.dashboard.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.dashboard.contract.QueryTypes.Batch;
import com.voltcanary.dashboard.domain.DashboardActor;
import com.voltcanary.dashboard.domain.DashboardFailure;
import com.voltcanary.dashboard.failure.DashboardFailureText;
import com.voltcanary.dashboard.query.DashboardWidgetQueries;
import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** Writes one JSON line for each finished group of panels, and a last line with the outcome. */
@Component
@RequiredArgsConstructor
public class DashboardPanelStream {

    static final String CONTENT_TYPE = "application/x-ndjson";

    private final DashboardWidgetQueries queries;
    private final ObjectMapper mapper;

    void write(
        String authorization,
        DashboardActor actor,
        UUID id,
        DashboardWidgetQueries.Request request,
        OutputStream output
    ) throws IOException {
        var groups = new Groups(output);
        try {
            var batch = queries.query(authorization, actor, id, request, false, groups);
            if (!groups.delivered) {
                line(output, batch);
            }
            line(
                output,
                mapper
                    .createObjectNode()
                    .put("complete", true)
                    .put("contextHash", batch.contextHash())
            );
        } catch (DashboardFailure failure) {
            line(
                output,
                mapper
                    .createObjectNode()
                    .put("errorCode", failure.code().name())
                    .put("explanation", DashboardFailureText.of(failure))
            );
        }
    }

    private void line(OutputStream output, Object value) throws IOException {
        output.write(mapper.writeValueAsBytes(value));
        output.write('\n');
        output.flush();
    }

    /** Sends every scope only with the first group that needs it. */
    @RequiredArgsConstructor
    private final class Groups implements Consumer<Batch> {

        private final OutputStream output;
        private final Set<String> sentScopes = new HashSet<>();
        private boolean delivered;

        @Override
        public void accept(Batch group) {
            delivered = true;
            Map<String, JsonNode> scopes = new LinkedHashMap<>();
            group.scopes().forEach((key, value) -> {
                if (sentScopes.add(key)) {
                    scopes.put(key, value);
                }
            });
            try {
                line(
                    output,
                    new Batch(
                        group.dashboardId(),
                        group.revision(),
                        group.draftEtag(),
                        group.contextHash(),
                        group.asOf(),
                        group.returnedAt(),
                        group.cached(),
                        group.panels(),
                        scopes
                    )
                );
            } catch (IOException failure) {
                throw new UncheckedIOException(failure);
            }
        }
    }
}

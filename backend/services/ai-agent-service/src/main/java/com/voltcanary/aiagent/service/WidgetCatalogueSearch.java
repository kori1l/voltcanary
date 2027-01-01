package com.voltcanary.aiagent.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.voltcanary.aiagent.domain.ConversationRedaction;
import com.voltcanary.aiagent.orchestration.contract.ModelAttemptPurpose;
import com.voltcanary.aiagent.orchestration.contract.SkillRegistry;
import com.voltcanary.aiagent.port.CapabilityEmbeddings;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.BiFunction;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;

/** Advisory search over owner contracts. Complete catalogue and validation remain authoritative. */
@RequiredArgsConstructor
public final class WidgetCatalogueSearch {

    private static final int MAX_QUERY_CHARACTERS = 4096;
    private static final int MAX_INDEX_CACHE_ENTRIES = 2;
    private static final int MAX_MATCHES = 8;
    private static final int MAX_CATALOGUE_WIDGETS = 64;
    private static final int MAX_INDEX_DOCUMENTS = 512;
    private static final int MAX_DOCUMENT_CHARACTERS = 2048;
    private static final int MAX_EMBEDDING_DIMENSIONS = 8192;
    private static final int MIN_EMBEDDING_DIMENSIONS = 1;
    private static final int UNKNOWN_EMBEDDING_DIMENSIONS = 0;
    private static final int QUERY_VECTOR_COUNT = 1;
    private static final double LEXICAL_SCORE_WEIGHT = 0.45;
    private static final double SEMANTIC_SCORE_WEIGHT = 0.55;
    private static final double MIN_MATCH_SCORE = 0;

    private enum SearchMode {
        LEXICAL_ONLY,
        HYBRID,
    }

    private enum Diagnostic {
        CATALOGUE_EMPTY_OR_OVERSIZED,
        EMBEDDINGS_DISABLED,
        EMPTY_QUERY,
        EMBEDDINGS_AVAILABLE,
        EMBEDDINGS_UNAVAILABLE_OR_INVALID,
    }

    public static final String VERSION = "widget-catalogue-v1";

    private record Document(String type, String setting, String text) {}

    private record Index(List<float[]> vectors, int dimensions) {}

    private record Ranked(Document document, double score) {}

    private final ObjectMapper mapper;
    private final CapabilityEmbeddings embeddings;
    private final Map<String, Index> indexes = new LinkedHashMap<>();

    public String identity() {
        return VERSION + ":" + (embeddings == null ? "lexical" : embeddings.identity());
    }

    public ObjectNode search(JsonNode catalogue, String message) {
        return search(catalogue, message, (purpose, texts) -> embeddings.embed(texts));
    }

    public ObjectNode search(
        JsonNode catalogue,
        String message,
        BiFunction<ModelAttemptPurpose, List<String>, List<float[]>> dispatch
    ) {
        var result = mapper.createObjectNode().put("version", VERSION).put("advisoryOnly", true);
        String digest = SkillRegistry.digest(identity() + ":" + catalogue);
        result.put("catalogueDigest", digest);
        var matches = result.putArray("matches");
        List<Document> documents = documents(catalogue);
        if (documents.isEmpty()) {
            return result
                .put("mode", SearchMode.LEXICAL_ONLY.name())
                .put("diagnostic", Diagnostic.CATALOGUE_EMPTY_OR_OVERSIZED.name())
                .put("embeddingCalls", 0);
        }
        String query = ConversationRedaction.text(message == null ? "" : message);
        query = query.substring(0, Math.min(MAX_QUERY_CHARACTERS, query.length()));
        var terms = terms(query);
        List<float[]> vectors = null;
        float[] queryVector = null;
        int calls = 0;
        Diagnostic diagnostic =
            embeddings == null ? Diagnostic.EMBEDDINGS_DISABLED : Diagnostic.EMPTY_QUERY;
        if (embeddings != null && !terms.isEmpty()) {
            try {
                Index index;
                synchronized (indexes) {
                    index = indexes.get(digest);
                    if (index == null) {
                        calls++;
                        var proposed = dispatch.apply(
                            ModelAttemptPurpose.CATALOGUE_INDEX,
                            documents.stream().map(Document::text).toList()
                        );
                        int dimensions = validate(
                            proposed,
                            documents.size(),
                            UNKNOWN_EMBEDDING_DIMENSIONS
                        );
                        // Copy arrays so mutable provider buffers cannot change an accepted index.
                        index = new Index(
                            proposed.stream().map(float[]::clone).toList(),
                            dimensions
                        );
                        if (indexes.size() >= MAX_INDEX_CACHE_ENTRIES) {
                            indexes.remove(indexes.keySet().iterator().next());
                        }
                        indexes.put(digest, index);
                    }
                }
                calls++;
                var queryVectors = dispatch.apply(
                    ModelAttemptPurpose.CATALOGUE_QUERY,
                    List.of(query)
                );
                validate(queryVectors, QUERY_VECTOR_COUNT, index.dimensions());
                queryVector = queryVectors.getFirst();
                vectors = index.vectors();
                diagnostic = Diagnostic.EMBEDDINGS_AVAILABLE;
            } catch (RuntimeException unavailable) {
                // Never include provider response bodies, endpoint, credentials or user query in diagnostics.
                diagnostic = Diagnostic.EMBEDDINGS_UNAVAILABLE_OR_INVALID;
            }
        }
        for (var item : ranked(documents, terms, vectors, queryVector)) {
            var match = matches
                .addObject()
                .put("widgetType", item.document().type())
                .put("score", item.score());
            if (!item.document().setting().isEmpty()) {
                match.put("settingKey", item.document().setting());
            }
        }
        return result
            .put("mode", (vectors == null ? SearchMode.LEXICAL_ONLY : SearchMode.HYBRID).name())
            .put("diagnostic", diagnostic.name())
            .put("embeddingCalls", calls);
    }

    /** Best matches first; without vectors the lexical score decides alone. */
    private static List<Ranked> ranked(
        List<Document> documents,
        Set<String> terms,
        List<float[]> vectors,
        float[] queryVector
    ) {
        var ranked = new ArrayList<Ranked>();
        for (int i = 0; i < documents.size(); i++) {
            var document = documents.get(i);
            var words = terms(document.text());
            double lexical = terms.isEmpty()
                ? 0
                : (double) terms.stream().filter(words::contains).count() / terms.size();
            double semantic =
                vectors == null ? 0 : Math.max(0, cosine(queryVector, vectors.get(i)));
            double score =
                vectors == null
                    ? lexical
                    : LEXICAL_SCORE_WEIGHT * lexical + SEMANTIC_SCORE_WEIGHT * semantic;
            if (score > MIN_MATCH_SCORE) {
                ranked.add(new Ranked(document, score));
            }
        }
        return ranked
            .stream()
            .sorted(
                Comparator.comparingDouble(Ranked::score)
                    .reversed()
                    .thenComparing(item -> item.document().type())
                    .thenComparing(item -> item.document().setting())
            )
            .limit(MAX_MATCHES)
            .toList();
    }

    public List<float[]> embed(List<String> texts) {
        return embeddings.embed(texts);
    }

    private static List<Document> documents(JsonNode catalogue) {
        if (!catalogue.isArray() || catalogue.size() > MAX_CATALOGUE_WIDGETS) {
            return List.of();
        }
        var documents = new ArrayList<Document>();
        for (var widget : catalogue) {
            String type = widget.path("type").asText();
            String documentText =
                type +
                " " +
                widget.path("title").asText() +
                " " +
                widget.path("description").asText();
            documents.add(
                new Document(
                    type,
                    "",
                    bounded(
                        documentText +
                            " " +
                            widget.path("visualizations") +
                            " " +
                            widget.at("/capabilities/dataKind") +
                            " " +
                            widget.at("/capabilities/valueTypes")
                    )
                )
            );
            for (var setting : widget.at("/capabilities/settingContracts")) {
                String key = setting.path("key").asText();
                documents.add(
                    new Document(
                        type,
                        key,
                        bounded(
                            type +
                                " " +
                                key +
                                " " +
                                setting.path("label").asText() +
                                " " +
                                setting.path("group").asText() +
                                " " +
                                setting.path("type").asText() +
                                " " +
                                setting.path("choices") +
                                " " +
                                widget.at("/capabilities/settingsSchema/properties/" + key)
                        )
                    )
                );
            }
            if (documents.size() > MAX_INDEX_DOCUMENTS) {
                return List.of();
            }
        }
        return List.copyOf(documents);
    }

    private static String bounded(String text) {
        return text.substring(0, Math.min(MAX_DOCUMENT_CHARACTERS, text.length()));
    }

    private static Set<String> terms(String text) {
        // Identifier splitting is lexical indexing, never intent routing or semantic fallback.
        return Arrays.stream(
            text
                .replaceAll("([a-z])([A-Z])", "$1 $2")
                .toLowerCase(Locale.ROOT)
                .split("[^\\p{L}\\p{N}]+")
        )
            .filter(term -> !term.isBlank())
            .collect(Collectors.toSet());
    }

    private static int validate(List<float[]> vectors, int count, int expected) {
        if (vectors == null || vectors.size() != count) {
            throw new IllegalArgumentException("Embedding count");
        }
        int dimensions = expected;
        for (float[] vector : vectors) {
            if (
                vector == null ||
                vector.length < MIN_EMBEDDING_DIMENSIONS ||
                vector.length > MAX_EMBEDDING_DIMENSIONS
            ) {
                throw new IllegalArgumentException("Embedding dimensions");
            }
            if (dimensions == UNKNOWN_EMBEDDING_DIMENSIONS) {
                dimensions = vector.length;
            }
            if (vector.length != dimensions) {
                throw new IllegalArgumentException("Embedding dimensions");
            }
            double norm = 0;
            for (float value : vector) {
                if (!Float.isFinite(value)) {
                    throw new IllegalArgumentException("Embedding value");
                }
                norm += (double) value * value;
            }
            if (norm == 0) {
                throw new IllegalArgumentException("Empty embedding");
            }
        }
        return dimensions;
    }

    private static double cosine(float[] left, float[] right) {
        double product = 0;
        double a = 0;
        double b = 0;
        for (int i = 0; i < left.length; i++) {
            product += (double) left[i] * right[i];
            a += (double) left[i] * left[i];
            b += (double) right[i] * right[i];
        }
        return product / Math.sqrt(a * b);
    }
}

package com.voltcanary.vcl;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/** A reference type identity, separate from a referenced record's identity or access rights. */
public sealed interface VclReferenceTarget {
    enum Kind {
        DATASET,
        RESOURCE,
    }

    VclReferenceTarget SPATIAL_FEATURE = resource(VclReferenceResourceKind.SPATIAL_FEATURE);
    String TYPE_KEY_SEPARATOR = ":";

    Kind kind();

    @JsonValue
    String typeKey();

    ObjectNode json();

    record Dataset(UUID datasetId) implements VclReferenceTarget {
        public Dataset {
            Objects.requireNonNull(datasetId);
        }

        public Kind kind() {
            return Kind.DATASET;
        }

        public String typeKey() {
            return kind().name() + TYPE_KEY_SEPARATOR + datasetId;
        }

        public ObjectNode json() {
            return JsonNodeFactory.instance
                .objectNode()
                .put("kind", kind().name())
                .put("datasetId", datasetId.toString());
        }

        @Override
        public String toString() {
            return typeKey();
        }
    }

    record Resource(VclReferenceResourceKind resourceKind) implements VclReferenceTarget {
        public Resource {
            Objects.requireNonNull(resourceKind);
        }

        public Kind kind() {
            return Kind.RESOURCE;
        }

        public String typeKey() {
            return kind().name() + TYPE_KEY_SEPARATOR + resourceKind.name();
        }

        public ObjectNode json() {
            return JsonNodeFactory.instance
                .objectNode()
                .put("kind", kind().name())
                .put("resourceKind", resourceKind.name());
        }

        @Override
        public String toString() {
            return typeKey();
        }
    }

    static Dataset dataset(UUID id) {
        return new Dataset(id);
    }

    static Resource resource(VclReferenceResourceKind kind) {
        return new Resource(kind);
    }

    static VclReferenceTarget from(JsonNode target) {
        if (!target.isObject()) {
            throw new IllegalArgumentException("Reference target must be an object");
        }
        Kind kind = Kind.valueOf(target.path("kind").asText());
        Set<String> fields = switch (kind) {
            case DATASET -> Set.of("kind", "datasetId");
            case RESOURCE -> Set.of("kind", "resourceKind");
        };
        if (target.size() != fields.size()) {
            throw new IllegalArgumentException("Invalid reference target fields");
        }
        target.fieldNames().forEachRemaining(field -> {
            if (!fields.contains(field)) {
                throw new IllegalArgumentException("Invalid reference target field");
            }
        });
        return switch (kind) {
            case DATASET -> dataset(canonicalUuid(target.path("datasetId").asText()));
            case RESOURCE -> resource(
                VclReferenceResourceKind.valueOf(target.path("resourceKind").asText())
            );
        };
    }

    @JsonCreator(mode = JsonCreator.Mode.DELEGATING)
    static VclReferenceTarget fromTypeKey(String key) {
        Objects.requireNonNull(key);
        int separator = key.indexOf(TYPE_KEY_SEPARATOR);
        if (separator < 0) {
            throw new IllegalArgumentException("Invalid reference type key");
        }
        Kind kind = Kind.valueOf(key.substring(0, separator));
        String identity = key.substring(separator + TYPE_KEY_SEPARATOR.length());
        return switch (kind) {
            case DATASET -> dataset(canonicalUuid(identity));
            case RESOURCE -> resource(VclReferenceResourceKind.valueOf(identity));
        };
    }

    private static UUID canonicalUuid(String value) {
        UUID id = UUID.fromString(value);
        if (!id.toString().equalsIgnoreCase(value)) {
            throw new IllegalArgumentException("Invalid dataset UUID");
        }
        return id;
    }
}

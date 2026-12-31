package com.voltcanary.vcl;

import com.fasterxml.jackson.databind.JsonNode;

/** A grammar-validated immutable snapshot, not an authorization or executable owner command. */
public final class VclDocument {

    public enum Kind {
        COLLECTION,
        QUERY,
        IMPORT,
        RULE,
        CONNECTION,
        MUTATION,
    }

    private final Kind kind;
    private final VclMutationOperation mutationOperation;
    private final VclQueryReadMode queryReadMode;
    private final VclImportMode importMode;
    private final VclImportFormat importFormat;
    private final JsonNode value;

    VclDocument(JsonNode value) {
        this.value = value.deepCopy();
        this.kind = Kind.valueOf(value.path("kind").textValue());
        this.mutationOperation =
            kind == Kind.MUTATION
                ? VclMutationOperation.fromWire(value.at("/spec/operation").textValue())
                : null;
        this.queryReadMode =
            kind == Kind.QUERY
                ? VclQueryReadMode.fromWire(value.at("/spec/read/mode").textValue())
                : null;
        this.importMode =
            kind == Kind.IMPORT ? VclImportMode.fromWire(value.at("/spec/mode").textValue()) : null;
        this.importFormat =
            kind == Kind.IMPORT
                ? VclImportFormat.fromWire(value.at("/spec/format/kind").textValue())
                : null;
    }

    public Kind kind() {
        return kind;
    }

    public VclMutationOperation mutationOperation() {
        if (kind != Kind.MUTATION) {
            throw new IllegalStateException("Mutation operation requires a mutation document");
        }
        return mutationOperation;
    }

    public VclQueryReadMode queryReadMode() {
        if (kind != Kind.QUERY) {
            throw new IllegalStateException("Query read mode requires a query document");
        }
        return queryReadMode;
    }

    public VclImportMode importMode() {
        if (kind != Kind.IMPORT) {
            throw new IllegalStateException("Import mode requires an import document");
        }
        return importMode;
    }

    public VclImportFormat importFormat() {
        if (kind != Kind.IMPORT) {
            throw new IllegalStateException("Import format requires an import document");
        }
        return importFormat;
    }

    public JsonNode json() {
        return value.deepCopy();
    }

    public JsonNode spec() {
        return value.path("spec").deepCopy();
    }
}

package com.voltcanary.analytics.vcl;

import com.voltcanary.vcl.VclCanonical;
import com.voltcanary.vcl.VclCompilation;
import com.voltcanary.vcl.VclDocument;
import com.voltcanary.vcl.VclException;
import com.voltcanary.vcl.VclGraphMethod;
import com.voltcanary.vcl.VclParser;
import com.voltcanary.vcl.VclRegistry;
import com.voltcanary.vcl.VclUnits;
import java.util.Objects;
import java.util.stream.StreamSupport;

/** Proves that the compiled session operator is still the one that the rule document declares. */
final class SessionPlanSource {

    private static final String PLAN_CHANGED = "SESSION_PLAN_CHANGED";

    private SessionPlanSource() {}

    static VclDocument document(
        VclCompilation compilation,
        VclParser parser,
        VclRegistry registry,
        VclUnits units
    ) {
        require(
            compilation != null && compilation.kind() == VclDocument.Kind.RULE,
            "RULE_REQUIRED"
        );
        require(
            registry.digest().equals(compilation.registryDigest()) &&
                units.digest().equals(compilation.unitRegistryDigest()),
            "REGISTRY_VERSION_UNAVAILABLE"
        );
        var document = parser.parse(compilation.canonicalDocument());
        require(
            compilation.documentDigest().equals(VclCanonical.documentDigest(document)) &&
                compilation.semanticDigest().equals(VclCanonical.semanticDigest(document)),
            PLAN_CHANGED
        );
        return document;
    }

    static VclCompilation.Node operator(
        VclCompilation compilation,
        VclDocument document,
        String nodeId,
        VclGraphMethod method
    ) {
        var node = compilation
            .graph()
            .stream()
            .filter(candidate -> nodeId.equals(candidate.id()) && candidate.method() == method)
            .findFirst()
            .orElseThrow(() -> new VclException("SESSION_OPERATOR_REQUIRED", ""));
        var authored = StreamSupport.stream(document.spec().path("nodes").spliterator(), false)
            .filter(value -> nodeId.equals(value.path("id").textValue()))
            .findFirst()
            .orElseThrow(() -> new VclException(PLAN_CHANGED, ""));
        require(
            node.method().matches(authored.path("method")) &&
                node.config().equals(authored.path("config")) &&
                Objects.equals(
                    node.inputs().get("events"),
                    authored.at("/inputs/events").textValue()
                ),
            PLAN_CHANGED
        );
        return node;
    }

    private static void require(boolean condition, String code) {
        if (!condition) {
            throw new VclException(code, "");
        }
    }
}

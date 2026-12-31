package com.voltcanary.ingestion.adapter.opcua;

import java.util.Arrays;
import java.util.List;
import org.eclipse.milo.opcua.sdk.client.OpcUaClient;
import org.eclipse.milo.opcua.stack.core.NodeIds;
import org.eclipse.milo.opcua.stack.core.UaException;
import org.eclipse.milo.opcua.stack.core.types.builtin.NodeId;
import org.eclipse.milo.opcua.stack.core.types.builtin.QualifiedName;
import org.eclipse.milo.opcua.stack.core.types.builtin.unsigned.UInteger;
import org.eclipse.milo.opcua.stack.core.types.structured.BrowsePath;
import org.eclipse.milo.opcua.stack.core.types.structured.RelativePath;
import org.eclipse.milo.opcua.stack.core.types.structured.RelativePathElement;

final class OpcUaNodeResolver {

    private OpcUaNodeResolver() {}

    static NodeId resolve(OpcUaClient client, OpcUaNodeMapping mapping) throws UaException {
        var namespaces = client.getNamespaceTable();
        var uri = mapping.namespaceUri();
        var index = uri == null ? null : namespaces.getIndex(uri);
        if (uri != null && index == null) {
            throw new IllegalArgumentException("namespaceUri");
        }
        if (mapping.nodeId() != null) {
            var id = NodeId.parse(mapping.nodeId());
            return index == null ? id : id.withNamespaceIndex(index);
        }
        var elements = Arrays.stream(mapping.browsePath().split("/", -1))
            .map(segment -> {
                if (segment.isBlank()) {
                    throw new IllegalArgumentException("browsePath");
                }
                var name =
                    index != null && !segment.contains(":")
                        ? new QualifiedName(index, segment)
                        : QualifiedName.parse(segment);
                return new RelativePathElement(NodeIds.HierarchicalReferences, false, true, name);
            })
            .toArray(RelativePathElement[]::new);
        var path = new BrowsePath(NodeIds.ObjectsFolder, new RelativePath(elements));
        var results = client.translateBrowsePaths(List.of(path)).getResults();
        if (results == null || results.length != 1 || !results[0].getStatusCode().isGood()) {
            throw new IllegalArgumentException("browsePath");
        }
        var targets = results[0].getTargets();
        if (
            targets == null ||
            targets.length != 1 ||
            !UInteger.MAX.equals(targets[0].getRemainingPathIndex()) ||
            !targets[0].getTargetId().isLocal()
        ) {
            throw new IllegalArgumentException("browsePath");
        }
        return targets[0].getTargetId().toNodeIdOrThrow(namespaces);
    }
}

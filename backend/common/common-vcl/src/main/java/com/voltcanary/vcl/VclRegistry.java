package com.voltcanary.vcl;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/** Method/config capability projections are derived from the same closed grammar used by the parser. */
public final class VclRegistry {

    private static final int UNDECLARED_ARITY = -1;

    public record Scalar(VclScalarMethod name, int arity, String signature) {}

    public record Operator(VclGraphMethod name, Set<String> ports, JsonNode configSchema) {
        public Operator {
            ports = Set.copyOf(ports);
            configSchema = configSchema.deepCopy();
        }

        @Override
        public JsonNode configSchema() {
            return configSchema.deepCopy();
        }
    }

    private final Map<VclScalarMethod, Scalar> scalars;
    private final Map<VclGraphMethod, Operator> operators;
    private final JsonNode schema;

    public VclRegistry(VclParser parser) {
        schema = parser.grammar();
        var scalarMap = new LinkedHashMap<VclScalarMethod, Scalar>();
        findCalls(schema.path("$defs").path("Expression"), scalarMap);
        scalars = Map.copyOf(scalarMap);
        var operatorMap = new LinkedHashMap<VclGraphMethod, Operator>();
        for (var variant : schema.at("/$defs/Rule/properties/nodes/items/oneOf")) {
            var properties = variant.path("properties");
            VclGraphMethod name = VclGraphMethod.fromWire(
                properties.at("/method/const").textValue()
            );
            var ports = new LinkedHashSet<String>();
            properties.at("/inputs/properties").fieldNames().forEachRemaining(ports::add);
            operatorMap.put(name, new Operator(name, ports, properties.path("config")));
        }
        operators = Map.copyOf(operatorMap);
        if (
            scalars.size() != VclScalarMethod.values().length ||
            operators.size() != VclGraphMethod.values().length
        ) {
            throw new IllegalStateException("VCL registry projection incomplete");
        }
    }

    private static void findCalls(JsonNode node, Map<VclScalarMethod, Scalar> result) {
        if (VclExpressionOperation.CALL.matches(node.at("/properties/op/const"))) {
            for (var clause : node.path("allOf")) {
                var condition = clause.at("/if/properties/method");
                var methods = condition.path("enum");
                int arity = clause.at("/then/properties/args/minItems").asInt(UNDECLARED_ARITY);
                if (condition.has("const")) {
                    VclScalarMethod name = VclScalarMethod.fromWire(
                        condition.path("const").textValue()
                    );
                    result.put(name, new Scalar(name, arity, signature(name)));
                }
                for (var method : methods) {
                    var name = VclScalarMethod.fromWire(method.textValue());
                    result.put(name, new Scalar(name, arity, signature(name)));
                }
            }
        }
        node.forEach(child -> findCalls(child, result));
    }

    public Map<VclScalarMethod, Scalar> scalars() {
        return scalars;
    }

    public Map<VclGraphMethod, Operator> operators() {
        return operators;
    }

    public JsonNode schema() {
        return schema.deepCopy();
    }

    public String digest() {
        var contract = JsonNodeFactory.instance.objectNode();
        contract.set("grammar", schema);
        contract.set("scalarKernels", VclScalarContracts.descriptor());
        return VclCanonical.sha256(VclCanonical.encode(contract));
    }

    public ObjectNode capabilities() {
        var result = JsonNodeFactory.instance
            .objectNode()
            .put("language", "VCL/1")
            .put("registryVersion", "vcl-1-spec-2");
        result.put("registryDigest", digest());
        result.set("scalarKernelContract", VclScalarContracts.descriptor());
        var scalarList = result.putArray("scalars");
        scalars
            .values()
            .stream()
            .sorted(Comparator.comparing(scalar -> scalar.name().wireValue()))
            .forEach(s ->
                scalarList
                    .addObject()
                    .put("method", s.name().wireValue())
                    .put("arity", s.arity())
                    .put("signature", s.signature())
            );
        var graph = result.putArray("operators");
        operators
            .values()
            .stream()
            .sorted(Comparator.comparing(operator -> operator.name().wireValue()))
            .forEach(o -> {
                var entry = graph.addObject().put("method", o.name().wireValue());
                var ports = entry.putArray("ports");
                o.ports().stream().sorted().forEach(ports::add);
                entry.set("configSchema", o.configSchema());
            });
        result.set("$defs", schema.path("$defs").deepCopy());
        return result;
    }

    private static String signature(VclScalarMethod method) {
        return switch (method) {
            case EQ, NE -> "(T,T)->Truth";
            case LT, LE, GT, GE -> "(Ordered<T>,T)->Truth";
            case AND, OR -> "(Truth,Truth)->Truth";
            case NOT -> "(Truth)->Truth";
            case IS_KNOWN, IS_NULL -> "(T?)->Truth";
            case ADD, SUBTRACT -> "(Numeric<T>,T)->T";
            case MULTIPLY, DIVIDE -> "(DECIMAL,DECIMAL)->DECIMAL";
            case CONVERT_UNIT -> "(Numeric,CONST<TEXT:UnitId>)->DECIMAL";
            case DURATION_FROM -> "(DECIMAL<1>,CONST<TEXT:DurationUnit>)->DURATION";
            case TEXT_EQ, TEXT_PREFIX -> "(TEXT,TEXT)->Truth";
            case DISTANCE_M -> "(POINT,POINT)->DECIMAL<m>";
            case INSIDE -> "(POINT,REF<SPATIAL_FEATURE>,DECIMAL<m>)->Truth";
        };
    }
}

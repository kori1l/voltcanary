package com.voltcanary.vcl;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;

final class VclExpressionTypes {

    private static final int MAX_EXPRESSION_DEPTH = 16;
    private static final int MAX_EXPRESSION_NODES = 128;
    private static final int ROOT_DEPTH = 1;
    private final VclRegistry registry;
    private final VclUnits units;
    private final Function<UUID, VclType> references;
    private int count;
    private final Map<JsonNode, VclType> inferred = new IdentityHashMap<>();

    VclExpressionTypes(VclRegistry registry, VclUnits units, Function<UUID, VclType> references) {
        this.registry = registry;
        this.units = units;
        this.references = references;
    }

    VclType predicate(JsonNode expression, Map<String, VclType> fields, String path) {
        var result = infer(expression, fields, path, ROOT_DEPTH);
        VclException.require(result.kind() == VclType.Kind.BOOLEAN, "PREDICATE_TYPE", path);
        return result;
    }

    VclType infer(JsonNode expression, Map<String, VclType> fields, String path) {
        return infer(expression, fields, path, ROOT_DEPTH);
    }

    private VclType infer(
        JsonNode expression,
        Map<String, VclType> fields,
        String path,
        int depth
    ) {
        VclException.require(
            depth <= MAX_EXPRESSION_DEPTH && ++count <= MAX_EXPRESSION_NODES,
            "EXPRESSION_LIMIT",
            path
        );
        var result = inferType(expression, fields, path, depth);
        inferred.put(expression, result);
        return result;
    }

    VclType inferredType(JsonNode expression) {
        return Objects.requireNonNull(inferred.get(expression), "Expression was not checked");
    }

    private VclType inferType(
        JsonNode expression,
        Map<String, VclType> fields,
        String path,
        int depth
    ) {
        VclExpressionOperation operation = VclExpressionOperation.fromWire(
            expression.path("op").textValue()
        );
        if (operation == VclExpressionOperation.FIELD) {
            return field(fields, expression.path("fieldId").asText(), path);
        }
        if (operation == VclExpressionOperation.CONST) {
            var literal = expression.path("literal");
            VclValues.normalized(literal);
            var result = VclType.from(literal);
            if (result.kind() == VclType.Kind.REF) {
                result = references.apply(UUID.fromString(literal.path("value").asText()));
            }
            if (result.numeric()) {
                units.require(result.unit(), path);
            }
            return result;
        }
        VclScalarMethod method = VclScalarMethod.parse(expression.path("method"), path);
        var contract = registry.scalars().get(method);
        VclException.require(contract != null, "METHOD_UNKNOWN", path);
        var args = expression.path("args");
        VclException.require(args.size() == contract.arity(), "METHOD_ARITY", path);
        var types = new ArrayList<VclType>();
        for (int i = 0; i < args.size(); i++) {
            types.add(infer(args.get(i), fields, path + "/args/" + i, depth + 1));
        }
        VclType a = types.getFirst();
        VclType b = types.size() > 1 ? types.get(1) : null;
        switch (method) {
            case IS_KNOWN, IS_NULL -> {
                return VclType.BOOLEAN;
            }
            case AND, OR, NOT -> {
                for (var type : types) {
                    require(type, VclType.Kind.BOOLEAN, path);
                }
                return VclType.BOOLEAN;
            }
            case EQ, NE, LT, LE, GT, GE -> {
                a.compatible(b, path);
                if (!Set.of(VclScalarMethod.EQ, VclScalarMethod.NE).contains(method)) {
                    VclException.require(
                        Set.of(
                            VclType.Kind.INT64,
                            VclType.Kind.DECIMAL,
                            VclType.Kind.TEXT,
                            VclType.Kind.DATE,
                            VclType.Kind.INSTANT,
                            VclType.Kind.DURATION,
                            VclType.Kind.NULL
                        ).contains(a.kind()),
                        "TYPE_NOT_ORDERED",
                        path
                    );
                }
                return VclType.BOOLEAN;
            }
            case TEXT_EQ, TEXT_PREFIX -> {
                require(a, VclType.Kind.TEXT, path);
                require(b, VclType.Kind.TEXT, path);
                return VclType.BOOLEAN;
            }
            case DISTANCE_M -> {
                require(a, VclType.Kind.POINT, path);
                require(b, VclType.Kind.POINT, path);
                return new VclType(VclType.Kind.DECIMAL, a.nullable() || b.nullable(), "m", null);
            }
            case INSIDE -> {
                require(a, VclType.Kind.POINT, path);
                require(b, VclType.Kind.REF, path);
                VclException.require(
                    VclReferenceTarget.SPATIAL_FEATURE.equals(b.referenceTarget()),
                    "REF_TYPE_MISMATCH",
                    path
                );
                require(types.get(2), VclType.Kind.DECIMAL, path);
                VclException.require(types.get(2).unit().equals("m"), "UNIT_MISMATCH", path);
                return VclType.BOOLEAN;
            }
            case CONVERT_UNIT, DURATION_FROM -> {
                VclException.require(a.numeric(), "TYPE_MISMATCH", path);
                VclException.require(
                    VclExpressionOperation.CONST.matches(args.get(1).path("op")) &&
                        b.kind() == VclType.Kind.TEXT,
                    "CONSTANT_UNIT_REQUIRED",
                    path
                );
                String target = args.get(1).at("/literal/value").asText();
                if (method == VclScalarMethod.DURATION_FROM) {
                    require(a, VclType.Kind.DECIMAL, path);
                    VclException.require(a.unit().equals("1"), "UNIT_MISMATCH", path);
                    VclDurationUnit.parse(target, path);
                    return new VclType(VclType.Kind.DURATION, a.nullable(), "1", null);
                }
                units.compatible(a.unit(), target, path);
                return new VclType(VclType.Kind.DECIMAL, a.nullable(), target, null);
            }
            case ADD, SUBTRACT, MULTIPLY, DIVIDE -> {
                VclException.require(a.numeric() && b.numeric(), "TYPE_MISMATCH", path);
                VclException.require(
                    !units.require(a.unit(), path).absolute() &&
                        !units.require(b.unit(), path).absolute(),
                    "UNIT_ARITHMETIC_UNSUPPORTED",
                    path
                );
                if (Set.of(VclScalarMethod.ADD, VclScalarMethod.SUBTRACT).contains(method)) {
                    a.compatible(b, path);
                    return new VclType(a.kind(), a.nullable() || b.nullable(), a.unit(), null);
                }
                require(a, VclType.Kind.DECIMAL, path);
                require(b, VclType.Kind.DECIMAL, path);
                String unit;
                if (b.unit().equals("1")) {
                    unit = a.unit();
                } else if (method == VclScalarMethod.MULTIPLY && a.unit().equals("1")) {
                    unit = b.unit();
                } else if (method == VclScalarMethod.DIVIDE && a.unit().equals(b.unit())) {
                    unit = "1";
                } else {
                    throw new VclException("UNIT_RESULT_UNREGISTERED", path);
                }
                return new VclType(VclType.Kind.DECIMAL, a.nullable() || b.nullable(), unit, null);
            }
            default -> throw new VclException("METHOD_UNKNOWN", path);
        }
    }

    static VclType field(Map<String, VclType> fields, String id, String path) {
        var result = fields.get(id.toLowerCase(Locale.ROOT));
        VclException.require(result != null, "FIELD_NOT_IN_SCOPE", path);
        return result;
    }

    static void require(VclType type, VclType.Kind kind, String path) {
        VclException.require(type.kind() == kind, "TYPE_MISMATCH", path);
    }
}

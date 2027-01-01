package com.voltcanary.device.configurable.adapter;

import com.fasterxml.jackson.databind.JsonNode;
import com.voltcanary.device.configurable.domain.NativeDataset;
import com.voltcanary.device.configurable.domain.NativeQueryProfile;
import com.voltcanary.vcl.VclException;
import com.voltcanary.vcl.VclExpressionOperation;
import com.voltcanary.vcl.VclScalarMethod;
import com.voltcanary.vcl.VclType;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Bounded v1 SQL projection. Unsupported scalar pushdown never falls back to a scan/local evaluator. */
final class NativeQuerySql {

    private static final char NUL_CHARACTER = '\0';

    private final NativeDataset dataset;
    private final List<Object> parameters = new ArrayList<>();

    NativeQuerySql(NativeDataset dataset) {
        this.dataset = dataset;
    }

    List<Object> parameters() {
        return parameters;
    }

    String predicate(JsonNode expression) {
        VclExpressionOperation op = VclExpressionOperation.fromWire(
            expression.path("op").textValue()
        );
        if (op == VclExpressionOperation.CONST) {
            var literal = expression.path("literal");
            var literalKind = VclType.Kind.valueOf(literal.path("type").textValue());
            if (literalKind == VclType.Kind.BOOLEAN) {
                return literal.path("value").asBoolean() ? "TRUE" : "FALSE";
            }
            if (literalKind == VclType.Kind.NULL) {
                return "NULL";
            }
            throw unsupported();
        }
        if (op == VclExpressionOperation.FIELD) {
            UUID field = UUID.fromString(expression.path("fieldId").asText());
            if (dataset.schema().type(field).kind() != VclType.Kind.BOOLEAN) {
                throw unsupported();
            }
            return field(field);
        }
        VclScalarMethod method = VclScalarMethod.parse(expression.path("method"), "");
        if (!NativeQueryProfile.METHODS.contains(method)) {
            throw unsupported();
        }
        var args = expression.path("args");
        return switch (method) {
            case AND, OR -> "(" +
                predicate(args.get(0)) +
                (method == VclScalarMethod.AND ? " AND " : " OR ") +
                predicate(args.get(1)) +
                ")";
            case NOT -> "(NOT " + predicate(args.get(0)) + ")";
            case IS_KNOWN -> {
                if (
                    VclExpressionOperation.fromWire(args.get(0).path("op").textValue()) ==
                    VclExpressionOperation.CALL
                ) {
                    throw unsupported();
                }
                yield "TRUE"; // Only known native values/null, never an unevaluated call that could fail.
            }
            case IS_NULL -> "(" + value(args.get(0)) + " IS NULL)";
            case EQ, NE, LT, LE, GT, GE -> {
                if (
                    method != VclScalarMethod.EQ &&
                    method != VclScalarMethod.NE &&
                    (equalityOnly(args.get(0)) || equalityOnly(args.get(1)))
                ) {
                    throw unsupported();
                }
                String sql = switch (method) {
                    case EQ -> "=";
                    case NE -> "<>";
                    case LT -> "<";
                    case LE -> "<=";
                    case GT -> ">";
                    case GE -> ">=";
                    default -> throw unsupported();
                };
                yield "(" + value(args.get(0)) + sql + value(args.get(1)) + ")";
            }
            default -> throw unsupported();
        };
    }

    private String value(JsonNode expression) {
        if (VclExpressionOperation.FIELD.matches(expression.path("op"))) {
            return field(UUID.fromString(expression.path("fieldId").asText()));
        }
        if (!VclExpressionOperation.CONST.matches(expression.path("op"))) {
            throw unsupported();
        }
        var literal = expression.path("literal");
        VclType.Kind kind = VclType.Kind.valueOf(literal.path("type").textValue());
        if (kind == VclType.Kind.NULL) {
            return "NULL";
        }
        Object value = switch (kind) {
            case BOOLEAN -> literal.path("value").booleanValue();
            case INT64, DURATION -> Long.parseLong(literal.path("value").asText());
            case DECIMAL -> new BigDecimal(literal.path("value").asText());
            case DATE -> LocalDate.parse(literal.path("value").asText());
            case INSTANT -> OffsetDateTime.parse(literal.path("value").asText());
            case TEXT, ENUM -> {
                String text = literal.path("value").asText();
                if (text.indexOf(NUL_CHARACTER) >= 0) {
                    throw new VclException("NATIVE_TEXT_UNSUPPORTED", "");
                }
                yield text;
            }
            default -> throw unsupported();
        };
        parameters.add(value);
        return "?";
    }

    private String field(UUID id) {
        if (id.equals(dataset.recordIdFieldId())) {
            return "record_id";
        }
        var type = dataset.schema().type(id);
        if (!NativeQueryProfile.supportsField(type.kind())) {
            throw unsupported();
        }
        if (!dataset.schema().indexes().contains(id)) {
            throw new VclException("INDEX_REQUIRED", "");
        }
        return NativeSqlLayout.identifier(NativeSqlLayout.column(id));
    }

    private boolean equalityOnly(JsonNode operand) {
        if (VclExpressionOperation.FIELD.matches(operand.path("op"))) {
            UUID id = UUID.fromString(operand.path("fieldId").asText());
            return (
                id.equals(dataset.recordIdFieldId()) ||
                NativeQueryProfile.EQUALITY_TYPES.contains(dataset.schema().type(id).kind())
            );
        }
        return NativeQueryProfile.EQUALITY_TYPES.contains(
            VclType.Kind.valueOf(operand.at("/literal/type").textValue())
        );
    }

    private static VclException unsupported() {
        return new VclException("QUERY_PUSHDOWN_UNSUPPORTED", "");
    }
}

package com.voltcanary.telemetry.variable.domain;

import com.voltcanary.common.events.telemetry.VariableContract;
import com.voltcanary.common.events.telemetry.VariableExpression;
import com.voltcanary.common.events.telemetry.VariableLanguage;
import com.voltcanary.common.events.telemetry.VariableOperation;
import com.voltcanary.common.events.telemetry.VariableUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/** Pure, bounded evaluator shared by live processing and preview in telemetry. */
@Component
public final class VariableEvaluator {

    private static final double FAHRENHEIT_FREEZING_POINT = 32;
    private static final double FAHRENHEIT_SCALE_NUMERATOR = 9;
    private static final double FAHRENHEIT_SCALE_DENOMINATOR = 5;
    private static final double CELSIUS_TO_KELVIN_OFFSET = 273.15;

    private static final class EvaluationFailure extends IllegalArgumentException {

        private final VariableEvaluationStatus status;

        private EvaluationFailure(VariableEvaluationStatus status) {
            super(status.name());
            this.status = status;
        }
    }

    public record Step(VariableOperation operation, double value, VariableUnit unit) {}

    public record Result(
        Double value,
        VariableUnit unit,
        VariableEvaluationStatus status,
        List<Step> steps
    ) {}

    private record Value(double number, VariableUnit unit) {}

    public Result evaluate(VariableContract contract, Map<String, Double> inputs) {
        List<Step> steps = new ArrayList<>();
        try {
            require(
                contract != null &&
                    VariableLanguage.VERSION.equals(contract.languageVersion()) &&
                    contract.inputs() != null &&
                    !contract.inputs().isEmpty() &&
                    contract.inputs().size() <= VariableLanguage.MAX_INPUTS &&
                    contract.unit() != null,
                VariableEvaluationStatus.INVALID_CONTRACT
            );
            require(
                inputs != null && inputs.keySet().equals(contract.inputs().keySet()),
                VariableEvaluationStatus.MISSING_INPUT
            );
            for (var entry : contract.inputs().entrySet()) {
                require(
                    entry.getValue() != null && entry.getValue().unit() != null,
                    VariableEvaluationStatus.INVALID_CONTRACT
                );
                Double value = inputs.get(entry.getKey());
                require(
                    value != null && Double.isFinite(value),
                    VariableEvaluationStatus.INVALID_INPUT
                );
                require(
                    entry.getValue().minimum() == null || value >= entry.getValue().minimum(),
                    VariableEvaluationStatus.INPUT_OUT_OF_RANGE
                );
                require(
                    entry.getValue().maximum() == null || value <= entry.getValue().maximum(),
                    VariableEvaluationStatus.INPUT_OUT_OF_RANGE
                );
            }
            var value = visit(
                contract.expression(),
                contract,
                inputs,
                steps,
                VariableLanguage.ROOT_EXPRESSION_DEPTH
            );
            require(
                compatible(value.unit(), contract.unit()),
                VariableEvaluationStatus.UNIT_MISMATCH
            );
            require(
                contract.minimum() == null || value.number() >= contract.minimum(),
                VariableEvaluationStatus.OUTPUT_OUT_OF_RANGE
            );
            require(
                contract.maximum() == null || value.number() <= contract.maximum(),
                VariableEvaluationStatus.OUTPUT_OUT_OF_RANGE
            );
            return new Result(
                value.number(),
                contract.unit(),
                VariableEvaluationStatus.OK,
                List.copyOf(steps)
            );
        } catch (EvaluationFailure failure) {
            return new Result(
                null,
                contract == null ? VariableUnit.NONE : contract.unit(),
                failure.status,
                List.copyOf(steps)
            );
        }
    }

    private Value visit(
        VariableExpression node,
        VariableContract contract,
        Map<String, Double> inputs,
        List<Step> steps,
        int depth
    ) {
        require(
            node != null &&
                node.op() != null &&
                depth <= VariableLanguage.MAX_EXPRESSION_DEPTH &&
                steps.size() < VariableLanguage.MAX_EXPRESSION_NODES,
            VariableEvaluationStatus.EXPRESSION_LIMIT
        );
        Value result;
        switch (node.op()) {
            case INPUT -> {
                require(
                    node.left() == null &&
                        node.right() == null &&
                        node.value() == null &&
                        node.alias() != null &&
                        contract.inputs().containsKey(node.alias()),
                    VariableEvaluationStatus.INVALID_INPUT_NODE
                );
                result = new Value(
                    inputs.get(node.alias()),
                    contract.inputs().get(node.alias()).unit()
                );
            }
            case CONSTANT -> {
                require(
                    node.left() == null &&
                        node.right() == null &&
                        node.alias() == null &&
                        node.value() != null &&
                        Double.isFinite(node.value()),
                    VariableEvaluationStatus.INVALID_CONSTANT
                );
                result = new Value(node.value(), VariableUnit.NONE);
            }
            case CONVERT -> {
                require(
                    node.value() == null && node.right() == null && node.alias() != null,
                    VariableEvaluationStatus.INVALID_CONVERSION
                );
                var input = visit(node.left(), contract, inputs, steps, depth + 1);
                result = convert(input, conversionTarget(node.alias()));
            }
            case ADD, SUBTRACT, MULTIPLY, DIVIDE -> {
                require(
                    node.alias() == null && node.value() == null,
                    VariableEvaluationStatus.INVALID_BINARY_NODE
                );
                var left = visit(node.left(), contract, inputs, steps, depth + 1);
                var right = visit(node.right(), contract, inputs, steps, depth + 1);
                result = calculate(node.op(), left, right);
            }
            default -> throw new EvaluationFailure(VariableEvaluationStatus.UNSUPPORTED_OPERATION);
        }
        require(Double.isFinite(result.number()), VariableEvaluationStatus.NONFINITE_OUTPUT);
        require(
            steps.size() < VariableLanguage.MAX_EXPRESSION_NODES,
            VariableEvaluationStatus.EXPRESSION_LIMIT
        );
        steps.add(new Step(node.op(), result.number(), result.unit()));
        return result;
    }

    private static Value convert(Value input, VariableUnit targetUnit) {
        double celsius = switch (input.unit()) {
            case CELSIUS, CELSIUS_SYMBOL -> input.number();
            case FAHRENHEIT, FAHRENHEIT_SYMBOL -> ((input.number() - FAHRENHEIT_FREEZING_POINT) *
                FAHRENHEIT_SCALE_DENOMINATOR) /
                FAHRENHEIT_SCALE_NUMERATOR;
            case KELVIN -> input.number() - CELSIUS_TO_KELVIN_OFFSET;
            default -> throw new EvaluationFailure(VariableEvaluationStatus.UNSUPPORTED_CONVERSION);
        };
        double converted = switch (targetUnit) {
            case CELSIUS, CELSIUS_SYMBOL -> celsius;
            case FAHRENHEIT, FAHRENHEIT_SYMBOL -> (celsius * FAHRENHEIT_SCALE_NUMERATOR) /
                FAHRENHEIT_SCALE_DENOMINATOR +
                FAHRENHEIT_FREEZING_POINT;
            case KELVIN -> celsius + CELSIUS_TO_KELVIN_OFFSET;
            default -> throw new EvaluationFailure(VariableEvaluationStatus.UNSUPPORTED_CONVERSION);
        };
        return new Value(converted, targetUnit);
    }

    private Value calculate(VariableOperation operation, Value left, Value right) {
        VariableUnit unit = arithmeticUnit(operation, left.unit(), right.unit());
        double value = switch (operation) {
            case ADD -> left.number() + right.number();
            case SUBTRACT -> left.number() - right.number();
            case MULTIPLY -> left.number() * right.number();
            case DIVIDE -> {
                require(right.number() != 0, VariableEvaluationStatus.DIVISION_BY_ZERO);
                yield left.number() / right.number();
            }
            case INPUT, CONSTANT, CONVERT -> throw new EvaluationFailure(
                VariableEvaluationStatus.INVALID_BINARY_NODE
            );
        };
        return new Value(value, unit);
    }

    private VariableUnit arithmeticUnit(
        VariableOperation op,
        VariableUnit left,
        VariableUnit right
    ) {
        if (op == VariableOperation.ADD || op == VariableOperation.SUBTRACT) {
            require(
                compatible(left, right) || left == VariableUnit.NONE || right == VariableUnit.NONE,
                VariableEvaluationStatus.UNIT_MISMATCH
            );
            return left == VariableUnit.NONE ? right : left;
        }
        if (op == VariableOperation.MULTIPLY) {
            if (left == VariableUnit.NONE || left == VariableUnit.RATIO) {
                return right;
            }
            if (right == VariableUnit.NONE || right == VariableUnit.RATIO) {
                return left;
            }
            if (
                (left == VariableUnit.VOLT && right == VariableUnit.AMPERE) ||
                (left == VariableUnit.AMPERE && right == VariableUnit.VOLT)
            ) {
                return VariableUnit.WATT;
            }
        } else {
            if (right == VariableUnit.NONE || right == VariableUnit.RATIO) {
                return left;
            }
            if (compatible(left, right)) {
                return VariableUnit.RATIO;
            }
        }
        throw new EvaluationFailure(VariableEvaluationStatus.UNSUPPORTED_UNIT_COMBINATION);
    }

    private boolean compatible(VariableUnit first, VariableUnit second) {
        return first != null && first.compatibleWith(second);
    }

    private VariableUnit conversionTarget(String alias) {
        try {
            return VariableUnit.fromWire(alias);
        } catch (IllegalArgumentException invalid) {
            throw new EvaluationFailure(VariableEvaluationStatus.UNSUPPORTED_CONVERSION);
        }
    }

    private void require(boolean condition, VariableEvaluationStatus diagnostic) {
        if (!condition) {
            throw new EvaluationFailure(diagnostic);
        }
    }
}

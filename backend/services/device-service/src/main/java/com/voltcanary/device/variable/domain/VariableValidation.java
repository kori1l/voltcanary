package com.voltcanary.device.variable.domain;

import com.voltcanary.common.events.telemetry.VariableContract;
import com.voltcanary.common.events.telemetry.VariableExpression;
import com.voltcanary.common.events.telemetry.VariableLanguage;
import com.voltcanary.common.events.telemetry.VariableOperation;
import com.voltcanary.common.events.telemetry.VariableOrigin;
import com.voltcanary.common.events.telemetry.VariableUnit;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/** Pure validation of the published language. Does not calculate sample values. */
public final class VariableValidation {

    private static final String KEY_PATTERN =
        "[A-Za-z][A-Za-z0-9_]{0," + (VariableLanguage.MAX_KEY_CHARACTERS - 1) + "}";
    private static final String ALIAS_PATTERN =
        "[a-zA-Z][a-zA-Z0-9_]{0," + (VariableLanguage.MAX_ALIAS_CHARACTERS - 1) + "}";

    private static final Set<String> RESERVED = Set.of(
        "latitude",
        "longitude",
        "speedKmh",
        "headingDeg",
        "ignition",
        "fuelPercent",
        "odometerKm",
        "activePowerW",
        "voltageV",
        "currentA",
        "energyWh",
        "rssi",
        "temperatureC",
        "vibrationMmS",
        "runtimeHours",
        "powerFactor",
        "frequencyHz",
        "configuredFields",
        "transport"
    );

    private VariableValidation() {}

    public static void metadata(
        String key,
        String label,
        VariableOrigin origin,
        VariableUnit unit
    ) {
        require(
            key != null &&
                key.matches(KEY_PATTERN) &&
                !key.startsWith("var_") &&
                !RESERVED.contains(key),
            "Invalid or reserved variable key"
        );
        require(
            label != null &&
                !label.isBlank() &&
                label.length() <= VariableLanguage.MAX_LABEL_CHARACTERS &&
                label.chars().noneMatch(Character::isISOControl),
            "Invalid label"
        );
        require(origin != null, "Invalid variable origin");
        require(unit != null, "Unsupported unit");
    }

    public static void contract(VariableContract contract) {
        require(contract != null, "Variable contract is required");
        metadata(contract.key(), contract.label(), contract.origin(), contract.unit());
        require(
            VariableLanguage.VERSION.equals(contract.languageVersion()),
            "Unsupported expression language"
        );
        require(
            contract.inputs() != null &&
                !contract.inputs().isEmpty() &&
                contract.inputs().size() <= VariableLanguage.MAX_INPUTS,
            "Use one to eight inputs"
        );
        contract.inputs().forEach((alias, input) -> {
            require(
                alias != null && alias.matches(ALIAS_PATTERN) && input != null,
                "Invalid input alias"
            );
            require(input.unit() != null, "Unsupported input unit");
            bounds(input.minimum(), input.maximum());
        });
        bounds(contract.minimum(), contract.maximum());
        Set<String> used = new HashSet<>();
        VariableUnit inferred = unit(
            contract.expression(),
            contract.inputs(),
            used,
            new int[] { 0 },
            VariableLanguage.ROOT_EXPRESSION_DEPTH
        );
        require(used.equals(contract.inputs().keySet()), "Every declared input must be used");
        require(compatible(inferred, contract.unit()), "Expression and output units differ");
        if (contract.origin() == VariableOrigin.OBSERVED) {
            require(
                contract.expression().op() == VariableOperation.INPUT &&
                    contract.inputs().size() == VariableLanguage.OBSERVED_INPUT_COUNT,
                "Observed variables must select exactly one input"
            );
        }
    }

    private static VariableUnit unit(
        VariableExpression node,
        Map<String, VariableContract.Input> inputs,
        Set<String> used,
        int[] count,
        int depth
    ) {
        require(
            node != null &&
                node.op() != null &&
                ++count[0] <= VariableLanguage.MAX_EXPRESSION_NODES &&
                depth <= VariableLanguage.MAX_EXPRESSION_DEPTH,
            "Expression exceeds node/depth limit"
        );
        return switch (node.op()) {
            case INPUT -> {
                require(
                    node.value() == null &&
                        node.left() == null &&
                        node.right() == null &&
                        node.alias() != null &&
                        inputs.containsKey(node.alias()),
                    "Invalid input node"
                );
                used.add(node.alias());
                yield inputs.get(node.alias()).unit();
            }
            case CONSTANT -> {
                require(
                    node.alias() == null &&
                        node.left() == null &&
                        node.right() == null &&
                        node.value() != null &&
                        Double.isFinite(node.value()),
                    "Invalid constant node"
                );
                yield VariableUnit.NONE;
            }
            case CONVERT -> {
                require(
                    node.value() == null &&
                        node.right() == null &&
                        node.alias() != null &&
                        VariableUnit.fromWire(node.alias()).isTemperature(),
                    "Invalid conversion target"
                );
                VariableUnit inputUnit = unit(node.left(), inputs, used, count, depth + 1);
                require(inputUnit.isTemperature(), "Unsupported unit conversion");
                yield VariableUnit.fromWire(node.alias());
            }
            case ADD, SUBTRACT, MULTIPLY, DIVIDE -> {
                require(node.alias() == null && node.value() == null, "Invalid binary node");
                VariableUnit left = unit(node.left(), inputs, used, count, depth + 1);
                VariableUnit right = unit(node.right(), inputs, used, count, depth + 1);
                yield arithmeticUnit(node.op(), left, right);
            }
            default -> throw new IllegalArgumentException("Unsupported expression operation");
        };
    }

    private static VariableUnit arithmeticUnit(
        VariableOperation operation,
        VariableUnit left,
        VariableUnit right
    ) {
        if (operation == VariableOperation.ADD || operation == VariableOperation.SUBTRACT) {
            require(
                compatible(left, right) || left == VariableUnit.NONE || right == VariableUnit.NONE,
                "Addition requires compatible units or a literal offset"
            );
            return left == VariableUnit.NONE ? right : left;
        }
        if (operation == VariableOperation.MULTIPLY) {
            if (left == VariableUnit.NONE || left == VariableUnit.RATIO) return right;
            if (right == VariableUnit.NONE || right == VariableUnit.RATIO) return left;
            if (
                (left == VariableUnit.VOLT && right == VariableUnit.AMPERE) ||
                (left == VariableUnit.AMPERE && right == VariableUnit.VOLT)
            ) return VariableUnit.WATT;
        } else {
            if (right == VariableUnit.NONE || right == VariableUnit.RATIO) return left;
            if (compatible(left, right)) return VariableUnit.RATIO;
        }
        throw new IllegalArgumentException("Unsupported unit combination");
    }

    private static boolean compatible(VariableUnit first, VariableUnit second) {
        return first != null && first.compatibleWith(second);
    }

    private static void bounds(Double minimum, Double maximum) {
        require(
            (minimum == null || Double.isFinite(minimum)) &&
                (maximum == null || Double.isFinite(maximum)) &&
                (minimum == null || maximum == null || minimum <= maximum),
            "Invalid numeric bounds"
        );
    }

    private static void require(boolean valid, String message) {
        if (!valid) throw new IllegalArgumentException(message);
    }
}

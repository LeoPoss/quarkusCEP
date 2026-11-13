package de.ur.service;

import de.ur.model.ConstraintCondition;
import de.ur.model.CorrelationCondition;

import java.math.BigDecimal;
import java.util.Set;

/**
 * Generates EPL query fragments from condition/correlation DTOs.
 * Keeps EPL-generation logic out of pure data carriers.
 */
public class EplQueryHelper {

    private static final Set<String> NUMERIC_OPERATORS = Set.of("<", ">", "<=", ">=");

    public static boolean isConditionValid(ConstraintCondition condition) {
        return condition != null
                && condition.param() != null && !condition.param().isBlank()
                && condition.operator() != null && !condition.operator().isBlank()
                && condition.value() != null && !condition.value().isBlank();
    }

    public static boolean isCorrelationValid(CorrelationCondition correlation) {
        return correlation != null
                && correlation.activationParam() != null && !correlation.activationParam().isBlank()
                && correlation.operator() != null && !correlation.operator().isBlank()
                && correlation.targetParam() != null && !correlation.targetParam().isBlank();
    }

    public static String toEplCondition(ConstraintCondition condition) {
        return toEplCondition(condition, "");
    }

    /**
     * @param prefix stream alias including the dot (e.g. "a."), empty inside a filter
     */
    public static String toEplCondition(ConstraintCondition condition, String prefix) {
        String safeParam = condition.param().replace("'", "''");
        String validOperator = "==".equals(condition.operator()) ? "=" : condition.operator();

        // Check for boolean type
        if ("true".equalsIgnoreCase(condition.value()) || "false".equalsIgnoreCase(condition.value())) {
            String booleanLiteral = condition.value().toUpperCase();
            return "cast(%spayload('%s'), boolean) %s %s".formatted(prefix, safeParam, validOperator, booleanLiteral);
        }

        // Check for numeric type
        try {
            new BigDecimal(condition.value());
            return "cast(%spayload('%s'), double) %s %s".formatted(prefix, safeParam, validOperator, condition.value());
        } catch (NumberFormatException e) {
            // Default to string type
            String safeValue = condition.value().replace("'", "''");
            return "%spayload('%s') %s '%s'".formatted(prefix, safeParam, validOperator, safeValue);
        }
    }

    public static String negateOperator(String operator) {
        return switch (operator) {
            case ">" -> "<=";
            case ">=" -> "<";
            case "<" -> ">=";
            case "<=" -> ">";
            case "=", "==" -> "!=";
            case "!=" -> "=";
            default -> throw new IllegalArgumentException("Unsupported operator: " + operator);
        };
    }

    public static String toEplCorrelation(CorrelationCondition correlation) {
        String safeActivationParam = correlation.activationParam().replace("'", "''");
        String safeTargetParam = correlation.targetParam().replace("'", "''");
        String validOperator = "==".equals(correlation.operator()) ? "=" : correlation.operator();

        if (NUMERIC_OPERATORS.contains(correlation.operator())) {
            return "cast(a.payload('%s'), double) %s cast(b.payload('%s'), double)"
                    .formatted(safeActivationParam, validOperator, safeTargetParam);
        } else {
            return "a.payload('%s') %s b.payload('%s')"
                    .formatted(safeActivationParam, validOperator, safeTargetParam);
        }
    }
}

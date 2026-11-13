package de.ur.model;

import java.util.Map;

public record ConstraintCondition(String param, String operator, String value, Long timer) {

    public boolean matches(Map<String, String> payload) {
        if (payload == null) {
            return true;
        }
        String actualValue = payload.get(param);
        if (actualValue == null) {
            return false;
        }

        return switch (operator) {
            case "=", "==" -> actualValue.equals(value);
            case "!=" -> !actualValue.equals(value);
            case "<", ">", "<=", ">=" -> {
                try {
                    double actual = Double.parseDouble(actualValue);
                    double expected = Double.parseDouble(value);
                    yield switch (operator) {
                        case "<" -> actual < expected;
                        case ">" -> actual > expected;
                        case "<=" -> actual <= expected;
                        default -> actual >= expected;
                    };
                } catch (NumberFormatException e) {
                    yield false;
                }
            }
            default -> false;
        };
    }
}

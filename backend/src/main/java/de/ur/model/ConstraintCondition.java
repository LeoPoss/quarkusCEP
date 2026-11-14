package de.ur.model;

import java.util.Map;

public record ConstraintCondition(String param, Operator operator, String value, Long timer) {

    public boolean matches(Map<String, String> payload) {
        if (payload == null) {
            return true;
        }
        String actualValue = payload.get(param);
        if (actualValue == null) {
            return false;
        }

        return operator.test(actualValue, value);
    }
}

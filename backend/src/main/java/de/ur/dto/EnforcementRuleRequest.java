package de.ur.dto;

import de.ur.model.Operator;

public record EnforcementRuleRequest(
        String name,
        String signalType,
        String conditionParam,
        Operator conditionOperator,
        String conditionValue,
        long durationSeconds,
        String actionEventType
) {
}

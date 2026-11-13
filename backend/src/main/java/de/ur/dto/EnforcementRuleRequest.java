package de.ur.dto;

public record EnforcementRuleRequest(
        String name,
        String signalType,
        String conditionParam,
        String conditionOperator,
        String conditionValue,
        long durationSeconds,
        String actionEventType
) {
}

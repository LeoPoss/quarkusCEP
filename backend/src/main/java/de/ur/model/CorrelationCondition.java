package de.ur.model;

public record CorrelationCondition(
        String activationParam,
        String operator,
        String targetParam
) {
}

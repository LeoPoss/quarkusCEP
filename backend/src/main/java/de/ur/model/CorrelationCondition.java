package de.ur.model;

public record CorrelationCondition(
        String activationParam,
        Operator operator,
        String targetParam
) {
}

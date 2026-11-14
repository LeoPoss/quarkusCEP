package de.ur.dto;

import de.ur.model.ConstraintCondition;
import de.ur.model.CorrelationCondition;

public record ConstraintRequest(
        String name,
        String activationEvent,
        String targetEvent,
        Long withinPeriod,
        String activationEventType,
        String targetEventType,
        ConstraintCondition targetCondition,
        ConstraintCondition activationCondition,
        CorrelationCondition correlationCondition,
        Boolean autoExecute,
        String autoExecutePayload
) {
}

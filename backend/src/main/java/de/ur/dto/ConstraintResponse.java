package de.ur.dto;

import de.ur.model.Constraint;
import de.ur.model.ConstraintCondition;
import de.ur.model.ConstraintStatus;
import de.ur.model.ConstraintType;
import de.ur.model.CorrelationCondition;
import de.ur.model.EplStatement;
import de.ur.model.Event;

import java.util.List;

public record ConstraintResponse(
        String name,
        ConstraintType type,
        ConstraintStatus status,
        Long withinPeriod,
        Event activationEvent,
        ConstraintCondition activationCondition,
        Event targetEvent,
        ConstraintCondition targetCondition,
        CorrelationCondition correlationCondition,
        boolean autoExecute,
        String autoExecutePayload,
        List<EplStatement> eplStatements
) {
    public static ConstraintResponse from(Constraint constraint) {
        return new ConstraintResponse(constraint.getName(), constraint.getType(), constraint.getStatus(),
                constraint.getWithinPeriod(), constraint.getActivationEvent(), constraint.getActivationCondition(),
                constraint.getTargetEvent(), constraint.getTargetCondition(), constraint.getCorrelationCondition(),
                constraint.isAutoExecute(), constraint.getAutoExecutePayload(), List.copyOf(constraint.getEplStatements()));
    }
}

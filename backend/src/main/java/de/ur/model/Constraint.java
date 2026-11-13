package de.ur.model;

import lombok.AllArgsConstructor;
import lombok.Data;

import java.util.ArrayList;

@Data
@AllArgsConstructor
public class Constraint {
    private String name;
    private Long withinPeriod;
    private ArrayList<EplStatement> eplStatements;
    private Event activationEvent;
    private ConstraintCondition activationCondition;
    private Event targetEvent;
    private ConstraintCondition targetCondition;
    private CorrelationCondition correlationCondition;
    private ConstraintType type;
    // Written by Esper listener threads, read by HTTP threads
    private volatile ConstraintStatus status;
    private boolean autoExecute;
    private String autoExecutePayload;

    public synchronized void updateStatus(ConstraintStatus status) {
        if (this.status == ConstraintStatus.PERMANENT_VIOLATION) {
            return;
        }
        if (this.status == ConstraintStatus.FULFILLED && isFulfillmentFinal()) {
            return;
        }
        this.status = status;
    }

    public boolean isFulfillmentFinal() {
        if (type == null) {
            return false;
        }
        return switch (type) {
            case EXISTENCE, NOT_EXISTENCE -> true;
            case PRECEDENCE, RESPONDED_EXISTENCE -> withinPeriod == null && correlationCondition == null;
            default -> false;
        };
    }
}

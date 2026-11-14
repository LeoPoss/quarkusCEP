package de.ur.model;

import lombok.Builder;
import lombok.Data;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

@Data
@Builder
public class Constraint {
    private String name;
    private Long withinPeriod;
    @Builder.Default
    private List<EplStatement> eplStatements = new CopyOnWriteArrayList<>();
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

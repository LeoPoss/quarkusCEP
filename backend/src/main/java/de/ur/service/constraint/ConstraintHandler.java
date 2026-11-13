package de.ur.service.constraint;

import de.ur.model.Constraint;
import de.ur.model.ConstraintCondition;
import de.ur.model.ConstraintType;
import de.ur.model.Event;
import de.ur.model.StatementType;

public interface ConstraintHandler {
    ConstraintType getType();

    void createDetectionQuery(StatementType type, Constraint constraint, Event event, ConstraintCondition condition);

    default void createFulfillmentQuery(Constraint constraint) {
    }

    default void createTemporaryViolationQuery(Constraint constraint) {
    }

    default void createPermanentViolationQuery(Constraint constraint) {
    }

    /**
     * Whether the hypothetical next event would permanently violate the constraint.
     * Must mirror the permanent violation query of the handler.
     */
    default boolean wouldViolate(Constraint constraint, Hypothesis hypothesis) {
        return false;
    }

    /**
     * Whether the permanent violation query stays deployed after the constraint was fulfilled.
     */
    default boolean monitorsAfterFulfillment() {
        return false;
    }
}

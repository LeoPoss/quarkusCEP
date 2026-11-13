package de.ur.service.constraint;

import de.ur.model.Constraint;
import de.ur.model.ConstraintType;
import de.ur.model.StatementType;
import jakarta.enterprise.context.ApplicationScoped;

@ApplicationScoped
public class NotPrecedenceConstraintHandler extends BaseConstraintHandler {
    @Override
    public ConstraintType getType() {
        return ConstraintType.NOT_PRECEDENCE;
    }

    @Override
    public void createFulfillmentQuery(Constraint constraint) {
        deploy(constraint, statusQuery(constraint, "TARGET"), StatementType.FULFILLMENT);

    }

    @Override
    public void createTemporaryViolationQuery(Constraint constraint) {
    }

    @Override
    public void createPermanentViolationQuery(Constraint constraint) {
        deploy(constraint, answeredQuery(constraint, true), StatementType.PERMANENT_VIOLATION);
    }

    @Override
    public boolean wouldViolate(Constraint constraint, Hypothesis hypothesis) {
        return hypothesis.isTarget() && (constraint.getWithinPeriod() != null
                ? hypothesis.activationSeenWithin(constraint.getWithinPeriod())
                : hypothesis.activationSeen());
    }
}

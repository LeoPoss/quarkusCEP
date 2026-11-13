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
        String name = constraint.getName();
        String query = """
                SELECT id, name, type, timestamp
                FROM constraintStatus
                WHERE name = '%s' AND type = 'TARGET'
                """.formatted(name);

        deploy(constraint, query, StatementType.FULFILLMENT);

    }

    @Override
    public void createTemporaryViolationQuery(Constraint constraint) {
    }

    @Override
    public void createPermanentViolationQuery(Constraint constraint) {
        String name = constraint.getName();
        String within = constraint.getWithinPeriod() != null
                ? " where timer:within(%d sec)".formatted(constraint.getWithinPeriod()) : "";
        String query = """
                SELECT b.id, b.name, b.type, b.timestamp as timestamp
                FROM PATTERN [every a=constraintStatus(type='ACTIVATION', name='%s') -> (b=constraintStatus(type='TARGET', name='%s'%s)%s)]
                """.formatted(name, name, targetCorrelation(constraint), within);

        deploy(constraint, query, StatementType.PERMANENT_VIOLATION);
    }

    @Override
    public boolean wouldViolate(Constraint constraint, Hypothesis hypothesis) {
        return hypothesis.isTarget() && (constraint.getWithinPeriod() != null
                ? hypothesis.activationSeenWithin(constraint.getWithinPeriod())
                : hypothesis.activationSeen());
    }
}

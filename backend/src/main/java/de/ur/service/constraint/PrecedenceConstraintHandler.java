package de.ur.service.constraint;

import de.ur.model.Constraint;
import de.ur.model.ConstraintType;
import de.ur.model.StatementType;
import de.ur.service.EplQueryHelper;
import jakarta.enterprise.context.ApplicationScoped;

@ApplicationScoped
public class PrecedenceConstraintHandler extends BaseConstraintHandler {
    @Override
    public ConstraintType getType() {
        return ConstraintType.PRECEDENCE;
    }

    @Override
    public void createFulfillmentQuery(Constraint constraint) {
        String name = constraint.getName();
        String query = """
                SELECT b.id, b.name, b.type, b.timestamp as timestamp
                FROM PATTERN [every a=constraintStatus(type='ACTIVATION', name='%s') -> b=constraintStatus(type='TARGET', name='%s'%s)]
                """.formatted(name, name, targetCorrelation(constraint));

        deploy(constraint, query, StatementType.FULFILLMENT, true);
    }

    @Override
    public void createTemporaryViolationQuery(Constraint constraint) {
        String name = constraint.getName();
        String query = """
                SELECT id, name, type, timestamp
                FROM constraintStatus
                WHERE name = '%s' AND type = 'TARGET'
                """.formatted(name);

        deploy(constraint, query, StatementType.TEMPORARY_VIOLATION, false);
    }

    @Override
    public void createPermanentViolationQuery(Constraint constraint) {
        String name = constraint.getName();
        String query = EplQueryHelper.isCorrelationValid(constraint.getCorrelationCondition())
                ? """
                SELECT b.id, b.name, b.type, b.timestamp as timestamp
                FROM PATTERN [every a=constraintStatus(type='TARGET', name='%s') -> (timer:interval(0 sec) and not b=constraintStatus(type='ACTIVATION', name='%s'%s))]
                """.formatted(name, name, activationCorrelation(constraint, "a"))
                : """
                SELECT b.id, b.name, b.type, b.timestamp as timestamp
                FROM PATTERN [b=constraintStatus(type='TARGET', name='%1$s') and not constraintStatus(type='ACTIVATION', name='%1$s')]
                """.formatted(name);

        deploy(constraint, query, StatementType.PERMANENT_VIOLATION, true);
    }

    @Override
    public boolean wouldViolate(Constraint constraint, Hypothesis hypothesis) {
        return hypothesis.isTarget() && !hypothesis.activationSeen();
    }
}

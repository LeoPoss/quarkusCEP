package de.ur.service.constraint;

import de.ur.model.Constraint;
import de.ur.model.ConstraintType;
import de.ur.model.StatementType;
import de.ur.service.EplQueryHelper;
import jakarta.enterprise.context.ApplicationScoped;

@ApplicationScoped
public class AlternatePrecedenceConstraintHandler extends BaseConstraintHandler {
    @Override
    public ConstraintType getType() {
        return ConstraintType.ALTERNATE_PRECEDENCE;
    }

    @Override
    public void createFulfillmentQuery(Constraint constraint) {
        String name = constraint.getName();
        String query = """
                SELECT b.id, b.name, b.type, b.timestamp as timestamp
                FROM PATTERN [every a=constraintStatus(type='ACTIVATION', name='%s') -> b=constraintStatus(type='TARGET', name='%s')]
                """.formatted(name, name);

        if (EplQueryHelper.isCorrelationValid(constraint.getCorrelationCondition())) {
            query = appendCondition(query, EplQueryHelper.toEplCorrelation(constraint.getCorrelationCondition()));
        }

        deploy(constraint, query, StatementType.FULFILLMENT, false);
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
        // Target without an activation since the previous target
        // ponytail: correlation ignored here, add filters on the correlated params when alternate templates need it
        String query = """
                SELECT b.id, b.name, b.type, b.timestamp as timestamp
                FROM PATTERN [every c=constraintStatus(type='TARGET', name='%1$s') -> (b=constraintStatus(type='TARGET', name='%1$s') and not constraintStatus(type='ACTIVATION', name='%1$s'))]
                """.formatted(name);

        deploy(constraint, query, StatementType.PERMANENT_VIOLATION, true);

        // First target without any activation before it
        String firstQuery = """
                SELECT b.id, b.name, b.type, b.timestamp as timestamp
                FROM PATTERN [b=constraintStatus(type='TARGET', name='%1$s') and not constraintStatus(type='ACTIVATION', name='%1$s')]
                """.formatted(name);

        deploy(constraint, firstQuery, StatementType.PERMANENT_VIOLATION, true);
    }

    @Override
    public boolean wouldViolate(Constraint constraint, Hypothesis hypothesis) {
        return hypothesis.isTarget() && !hypothesis.activationPending();
    }

    @Override
    public boolean monitorsAfterFulfillment() {
        return true;
    }
}

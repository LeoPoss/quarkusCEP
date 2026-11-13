package de.ur.service.constraint;

import de.ur.model.Constraint;
import de.ur.model.ConstraintType;
import de.ur.model.StatementType;
import de.ur.service.EplQueryHelper;
import jakarta.enterprise.context.ApplicationScoped;

@ApplicationScoped
public class ChainPrecedenceConstraintHandler extends BaseConstraintHandler {
    @Override
    public ConstraintType getType() {
        return ConstraintType.CHAIN_PRECEDENCE;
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
        if (constraint.getActivationEvent() == null || constraint.getTargetEvent() == null) {
            return;
        }
        String activationMatch = eventMatch("a", constraint.getActivationEvent(), constraint.getActivationCondition());
        if (EplQueryHelper.isCorrelationValid(constraint.getCorrelationCondition())) {
            activationMatch += " AND " + EplQueryHelper.toEplCorrelation(constraint.getCorrelationCondition());
        }
        String targetMatch = eventMatch("b", constraint.getTargetEvent(), constraint.getTargetCondition());

        // Target directly after a task that is no matching activation
        String query = """
                SELECT b.id as id, b.timestamp as timestamp
                FROM PATTERN [every a=GenericEvent(task=true) -> b=GenericEvent(task=true)]
                WHERE %s AND NOT coalesce(%s, false)
                """.formatted(targetMatch, activationMatch);

        deploy(constraint, query, StatementType.PERMANENT_VIOLATION, true);

        // Target as the very first task
        String firstQuery = """
                SELECT b.id as id, b.timestamp as timestamp
                FROM PATTERN [b=GenericEvent(task=true)]
                WHERE %s
                """.formatted(targetMatch);

        deploy(constraint, firstQuery, StatementType.PERMANENT_VIOLATION, true);
    }

    @Override
    public boolean wouldViolate(Constraint constraint, Hypothesis hypothesis) {
        return hypothesis.isTarget() && !hypothesis.lastTaskIsActivation();
    }
}

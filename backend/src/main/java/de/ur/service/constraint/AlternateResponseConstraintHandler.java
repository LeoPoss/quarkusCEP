package de.ur.service.constraint;

import de.ur.model.Constraint;
import de.ur.model.ConstraintStatus;
import de.ur.model.ConstraintType;
import de.ur.model.StatementType;
import de.ur.service.EplQueryHelper;
import jakarta.enterprise.context.ApplicationScoped;

@ApplicationScoped
public class AlternateResponseConstraintHandler extends BaseConstraintHandler {
    @Override
    public ConstraintType getType() {
        return ConstraintType.ALTERNATE_RESPONSE;
    }

    @Override
    public void createFulfillmentQuery(Constraint constraint) {
        String name = constraint.getName();
        String query = """
                SELECT b.id, b.name, b.type, b.timestamp as timestamp
                FROM pattern [
                    every a=constraintStatus(type='ACTIVATION', name='%1$s')
                    -> b=constraintStatus(type='TARGET', name='%1$s')
                ]
                """.formatted(name);

        if (EplQueryHelper.isCorrelationValid(constraint.getCorrelationCondition())) {
            query = appendCondition(query, EplQueryHelper.toEplCorrelation(constraint.getCorrelationCondition()));
        }

        deploy(constraint, query, StatementType.FULFILLMENT, true);
    }

    @Override
    public void createTemporaryViolationQuery(Constraint constraint) {
        String name = constraint.getName();
        String query = """
                SELECT b.id, b.name, b.type, b.timestamp as timestamp
                FROM pattern [
                    every (
                        a=constraintStatus(type='ACTIVATION', name='%1$s')
                        -> (timer:interval(1 sec) and not b=constraintStatus(type='TARGET', name='%1$s'))
                    )
                ]
                """.formatted(name);

        if (EplQueryHelper.isCorrelationValid(constraint.getCorrelationCondition())) {
            query = appendCondition(query, EplQueryHelper.toEplCorrelation(constraint.getCorrelationCondition()));
        }

        deploy(constraint, query, StatementType.TEMPORARY_VIOLATION, false);
    }

    @Override
    public void createPermanentViolationQuery(Constraint constraint) {
        String name = constraint.getName();
        // Second activation before the target of the first one
        // ponytail: correlation ignored here, add filters on the correlated params when alternate templates need it
        String query = """
                SELECT c.id, c.name, c.type, c.timestamp as timestamp
                FROM pattern [
                    every a=constraintStatus(type='ACTIVATION', name='%1$s')
                    -> (c=constraintStatus(type='ACTIVATION', name='%1$s')
                        and not constraintStatus(type='TARGET', name='%1$s'))
                ]
                """.formatted(name);

        deploy(constraint, query, StatementType.PERMANENT_VIOLATION, true);
    }

    @Override
    public boolean wouldViolate(Constraint constraint, Hypothesis hypothesis) {
        return hypothesis.isActivation()
                && (constraint.getStatus() == ConstraintStatus.TEMPORARY_VIOLATION || hypothesis.activationPending());
    }
}

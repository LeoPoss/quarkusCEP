package de.ur.service.constraint;

import de.ur.model.Constraint;
import de.ur.model.ConstraintType;
import de.ur.model.StatementType;
import de.ur.service.EplQueryHelper;
import jakarta.enterprise.context.ApplicationScoped;

@ApplicationScoped
public class RespondedExistenceConstraintHandler extends BaseConstraintHandler {
    @Override
    public ConstraintType getType() {
        return ConstraintType.RESPONDED_EXISTENCE;
    }

    @Override
    public void createFulfillmentQuery(Constraint constraint) {
        String name = constraint.getName();
        String query = """
                SELECT a.id, a.name, a.type, a.timestamp as timestamp
                FROM pattern [
                    every (
                        b=constraintStatus(type='TARGET', name='%1$s')
                        -> a=constraintStatus(type='ACTIVATION', name='%1$s')
                    )
                ]
                """.formatted(name);

        if (EplQueryHelper.isCorrelationValid(constraint.getCorrelationCondition())) {
            query = appendCondition(query, EplQueryHelper.toEplCorrelation(constraint.getCorrelationCondition()));
        }

        deploy(constraint, query, StatementType.FULFILLMENT, true);


        // Also need to handle the case when B happens after A
        String query2 = """
                SELECT b.id, b.name, b.type, b.timestamp as timestamp
                FROM pattern [
                    every a=constraintStatus(type='ACTIVATION', name='%1$s')
                    -> b=constraintStatus(type='TARGET', name='%1$s')
                ]
                """.formatted(name);

        if (EplQueryHelper.isCorrelationValid(constraint.getCorrelationCondition())) {
            query2 = appendCondition(query2, EplQueryHelper.toEplCorrelation(constraint.getCorrelationCondition()));
        }

        deploy(constraint, query2, StatementType.FULFILLMENT, true);
    }

    @Override
    public void createTemporaryViolationQuery(Constraint constraint) {
        String name = constraint.getName();
        String query = """
                SELECT id, name, type, timestamp
                FROM constraintStatus
                WHERE name = '%s' AND type = 'ACTIVATION'
                """.formatted(name);

        deploy(constraint, query, StatementType.TEMPORARY_VIOLATION, false);
    }

    @Override
    public void createPermanentViolationQuery(Constraint constraint) {
        // Responded existence doesn't have a permanent violation
    }
}

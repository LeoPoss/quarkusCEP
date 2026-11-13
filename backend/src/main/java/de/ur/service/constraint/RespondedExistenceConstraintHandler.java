package de.ur.service.constraint;

import de.ur.model.Constraint;
import de.ur.model.ConstraintType;
import de.ur.model.StatementType;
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
                        -> a=constraintStatus(type='ACTIVATION', name='%1$s'%2$s)
                    )
                ]
                """.formatted(name, activationCorrelation(constraint, "b"));

        deploy(constraint, query, StatementType.FULFILLMENT, true);


        // Also need to handle the case when B happens after A
        String query2 = """
                SELECT b.id, b.name, b.type, b.timestamp as timestamp
                FROM pattern [
                    every a=constraintStatus(type='ACTIVATION', name='%1$s')
                    -> b=constraintStatus(type='TARGET', name='%1$s'%2$s)
                ]
                """.formatted(name, targetCorrelation(constraint));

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

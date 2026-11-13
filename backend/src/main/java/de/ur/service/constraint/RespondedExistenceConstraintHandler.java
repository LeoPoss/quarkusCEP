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
        if (looksBack(constraint)) {
            deploy(constraint, "SELECT a.id, a.name, a.type, a.timestamp as timestamp "
                    + fromLookBack(constraint, "a", ""), StatementType.FULFILLMENT);

            String within = constraint.getWithinPeriod() != null
                    ? " where timer:within(%d sec)".formatted(constraint.getWithinPeriod()) : "";
            String answered = """
                    SELECT b.id, b.name, b.type, b.timestamp as timestamp
                    FROM pattern [
                        every a=constraintStatus(type='OPEN', name='%1$s')
                        -> (b=constraintStatus(type='TARGET', name='%1$s'%2$s)%3$s)
                    ]
                    """.formatted(name, targetCorrelation(constraint), within);

            deploy(constraint, answered, StatementType.FULFILLMENT);
            return;
        }
        String query = """
                SELECT a.id, a.name, a.type, a.timestamp as timestamp
                FROM pattern [
                    every (
                        b=constraintStatus(type='TARGET', name='%1$s')
                        -> a=constraintStatus(type='ACTIVATION', name='%1$s')
                    )
                ]
                """.formatted(name);

        deploy(constraint, query, StatementType.FULFILLMENT);


        String query2 = """
                SELECT b.id, b.name, b.type, b.timestamp as timestamp
                FROM pattern [
                    every a=constraintStatus(type='ACTIVATION', name='%1$s')
                    -> b=constraintStatus(type='TARGET', name='%1$s')
                ]
                """.formatted(name);

        deploy(constraint, query2, StatementType.FULFILLMENT);
    }

    @Override
    public void createTemporaryViolationQuery(Constraint constraint) {
        String name = constraint.getName();
        String query = looksBack(constraint)
                ? "INSERT INTO constraintStatus SELECT a.id as id, a.name as name, 'OPEN' as type, "
                        + "a.timestamp as timestamp, a.payload as payload " + fromLookBack(constraint, "a", "NOT ")
                : """
                SELECT id, name, type, timestamp
                FROM constraintStatus
                WHERE name = '%s' AND type = 'ACTIVATION'
                """.formatted(name);

        deploy(constraint, query, StatementType.TEMPORARY_VIOLATION);
    }

    @Override
    public void createPermanentViolationQuery(Constraint constraint) {
        deployDeadline(constraint, "OPEN");
    }
}

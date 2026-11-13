package de.ur.service.constraint;

import de.ur.model.Constraint;
import de.ur.model.ConstraintType;
import de.ur.model.StatementType;
import jakarta.enterprise.context.ApplicationScoped;

@ApplicationScoped
public class NotExistenceConstraintHandler extends BaseConstraintHandler {
    @Override
    public ConstraintType getType() {
        return ConstraintType.NOT_EXISTENCE;
    }

    @Override
    public void createPermanentViolationQuery(Constraint constraint) {
        String name = constraint.getName();
        String query = """
                SELECT id, name, type, timestamp
                FROM constraintStatus
                WHERE name = '%s' AND type = 'TARGET'
                """.formatted(name);

        deploy(constraint, query, StatementType.PERMANENT_VIOLATION, false);
    }


    @Override
    public void createTemporaryViolationQuery(Constraint constraint) {
        String name = constraint.getName();
        String query = """
                INSERT INTO constraintStatus
                SELECT '%s' as name, 'ACTIVATION' as type
                FROM PATTERN [
                     every a=GenericEvent() -> (timer:interval(0 sec) and not GenericEvent())
                 ];""".formatted(name);

        deploy(constraint, query, StatementType.TEMPORARY_VIOLATION, false);
    }

    @Override
    public void createFulfillmentQuery(Constraint constraint) {
        String name = constraint.getName();
        if (constraint.getWithinPeriod() != null) {
            String query = """
                            INSERT INTO constraintStatus
                            SELECT '%s' as name, 'FULFILLMENT' as type, a.timestamp as timestamp
                            FROM PATTERN [
                                a=constraintStatus(type='ACTIVATION', name='%s')
                                                        -> (timer:interval(%d sec) and not b=constraintStatus(type='TARGET', name='%s'))
                            ]
                    """.formatted(name, name, constraint.getWithinPeriod(), name);


            deploy(constraint, query, StatementType.FULFILLMENT, true);
        }
    }

    @Override
    public boolean wouldViolate(Constraint constraint, Hypothesis hypothesis) {
        return hypothesis.isTarget();
    }
}

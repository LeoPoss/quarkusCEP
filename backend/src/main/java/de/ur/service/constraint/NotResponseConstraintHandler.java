package de.ur.service.constraint;

import de.ur.model.Constraint;
import de.ur.model.ConstraintType;
import de.ur.model.StatementType;
import jakarta.enterprise.context.ApplicationScoped;

@ApplicationScoped
public class NotResponseConstraintHandler extends BaseConstraintHandler {
    @Override
    public ConstraintType getType() {
        return ConstraintType.NOT_RESPONSE;
    }

    @Override
    public void createFulfillmentQuery(Constraint constraint) {
        String name = constraint.getName();
       if (constraint.getWithinPeriod() != null) {
           String query = """
                        INSERT INTO constraintStatus
                        SELECT '%s' as name, 'PERMANENT_VIOLATION' as type, a.timestamp as timestamp
                        FROM PATTERN [
                            every a=constraintStatus(type='ACTIVATION', name='%s')
                                                    -> (timer:interval(%d sec) and not b=constraintStatus(type='TARGET', name='%s'%s))
                        ]
                """.formatted(name, name, constraint.getWithinPeriod(), name, targetCorrelation(constraint));


           deploy(constraint, query, StatementType.FULFILLMENT);
       }
    }

    @Override
    public void createTemporaryViolationQuery(Constraint constraint) {
        String name = constraint.getName();
        String query = """
                SELECT id, name, type, timestamp
                FROM constraintStatus
                WHERE name = '%s' AND type = 'ACTIVATION'
                """.formatted(name);

        deploy(constraint, query, StatementType.TEMPORARY_VIOLATION);
    }

    @Override
    public void createPermanentViolationQuery(Constraint constraint) {
        String name = constraint.getName();
        String within = constraint.getWithinPeriod() != null
                ? " where timer:within(%d sec)".formatted(constraint.getWithinPeriod()) : "";
        String query = """
                SELECT b.id, b.name, b.type, b.timestamp as timestamp
                FROM PATTERN [
                    every a=constraintStatus(type='ACTIVATION', name='%s')
                    -> (b=constraintStatus(type='TARGET', name='%s'%s)%s)
                ]
                """.formatted(name, name, targetCorrelation(constraint), within);

        deploy(constraint, query, StatementType.PERMANENT_VIOLATION);
    }

    @Override
    public boolean wouldViolate(Constraint constraint, Hypothesis hypothesis) {
        if (constraint.getWithinPeriod() != null) {
            return hypothesis.isTarget() && hypothesis.activationSeenWithin(constraint.getWithinPeriod());
        }
        return hypothesis.isTarget()
                && (activationOpen(constraint) || hypothesis.activationSeen());
    }
}

package de.ur.service.constraint;

import de.ur.model.Constraint;
import de.ur.model.ConstraintType;
import de.ur.model.StatementType;
import de.ur.service.EsperService;
import jakarta.inject.Singleton;

@Singleton
public class NotExistenceConstraintHandler extends BaseConstraintHandler {
    NotExistenceConstraintHandler(EsperService esperService) {
        super(esperService);
    }

    @Override
    public ConstraintType getType() {
        return ConstraintType.NOT_EXISTENCE;
    }

    @Override
    public void createPermanentViolationQuery(Constraint constraint) {
        deploy(constraint, statusQuery(constraint, "TARGET"), StatementType.PERMANENT_VIOLATION);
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

        deploy(constraint, query, StatementType.TEMPORARY_VIOLATION);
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


            deploy(constraint, query, StatementType.FULFILLMENT);
        }
    }

    @Override
    public boolean wouldViolate(Constraint constraint, Hypothesis hypothesis) {
        return hypothesis.isTarget();
    }
}

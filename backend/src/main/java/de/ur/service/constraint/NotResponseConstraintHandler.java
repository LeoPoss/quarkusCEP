package de.ur.service.constraint;

import de.ur.model.Constraint;
import de.ur.model.ConstraintType;
import de.ur.model.StatementType;
import de.ur.service.EsperService;
import jakarta.inject.Singleton;

@Singleton
public class NotResponseConstraintHandler extends BaseConstraintHandler {
    NotResponseConstraintHandler(EsperService esperService) {
        super(esperService);
    }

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
        deploy(constraint, statusQuery(constraint, "ACTIVATION"), StatementType.TEMPORARY_VIOLATION);
    }

    @Override
    public void createPermanentViolationQuery(Constraint constraint) {
        deploy(constraint, answeredQuery(constraint, true), StatementType.PERMANENT_VIOLATION);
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

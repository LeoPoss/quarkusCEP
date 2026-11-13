package de.ur.service.constraint;

import de.ur.model.Constraint;
import de.ur.model.ConstraintStatus;
import de.ur.model.ConstraintType;
import de.ur.model.StatementType;
import de.ur.service.EplQueryHelper;
import de.ur.service.EsperService;
import jakarta.inject.Singleton;

@Singleton
public class ChainResponseConstraintHandler extends BaseConstraintHandler {
    ChainResponseConstraintHandler(EsperService esperService) {
        super(esperService);
    }

    @Override
    public ConstraintType getType() {
        return ConstraintType.CHAIN_RESPONSE;
    }

    @Override
    public void createFulfillmentQuery(Constraint constraint) {
        deploy(constraint, answeredQuery(constraint, false), StatementType.FULFILLMENT);
    }

    @Override
    public void createTemporaryViolationQuery(Constraint constraint) {
        deploy(constraint, statusQuery(constraint, "ACTIVATION"), StatementType.TEMPORARY_VIOLATION);
    }

    @Override
    public void createPermanentViolationQuery(Constraint constraint) {
        String name = constraint.getName();
        if (constraint.getTargetEvent() == null) {
            return;
        }
        String targetMatch = eventMatch("b", constraint.getTargetEvent(), constraint.getTargetCondition());
        if (EplQueryHelper.isCorrelationValid(constraint.getCorrelationCondition())) {
            targetMatch += " AND " + EplQueryHelper.toEplCorrelation(constraint.getCorrelationCondition());
        }

        // Next task after the activation is no matching target
        String query = """
                SELECT b.id as id, b.timestamp as timestamp
                FROM PATTERN [every a=constraintStatus(type='ACTIVATION', name='%s') -> b=GenericEvent(task=true)]
                WHERE NOT coalesce(%s, false)
                """.formatted(name, targetMatch);

        deploy(constraint, query, StatementType.PERMANENT_VIOLATION);
        deployDeadline(constraint);
    }

    @Override
    public boolean wouldViolate(Constraint constraint, Hypothesis hypothesis) {
        return constraint.getStatus() == ConstraintStatus.TEMPORARY_VIOLATION && !(hypothesis.isTarget()
                && (constraint.getCorrelationCondition() == null || hypothesis.lastTaskIsActivation()));
    }
}

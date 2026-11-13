package de.ur.service.constraint;

import de.ur.model.Constraint;
import de.ur.model.ConstraintType;
import de.ur.model.CorrelationCondition;
import de.ur.model.StatementType;
import de.ur.service.EplQueryHelper;
import de.ur.service.EsperService;
import jakarta.inject.Singleton;

import java.util.Set;

@Singleton
public class AlternateResponseConstraintHandler extends BaseConstraintHandler {
    AlternateResponseConstraintHandler(EsperService esperService) {
        super(esperService);
    }

    @Override
    public ConstraintType getType() {
        return ConstraintType.ALTERNATE_RESPONSE;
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
        // With an equality correlation only an activation of the same instance competes
        CorrelationCondition correlation = constraint.getCorrelationCondition();
        String sameInstance = EplQueryHelper.isCorrelationValid(correlation) && Set.of("=", "==").contains(correlation.operator())
                ? ", payload('%1$s') = a.payload('%1$s')".formatted(correlation.activationParam().replace("'", "''")) : "";

        // Second activation before the correlating target of the first one
        String query = """
                SELECT c.id, c.name, c.type, c.timestamp as timestamp
                FROM pattern [
                    every a=constraintStatus(type='ACTIVATION', name='%1$s')
                    -> (c=constraintStatus(type='ACTIVATION', name='%1$s'%3$s)
                        and not constraintStatus(type='TARGET', name='%1$s'%2$s))
                ]
                """.formatted(name, targetCorrelation(constraint), sameInstance);

        deploy(constraint, query, StatementType.PERMANENT_VIOLATION);
        deployDeadline(constraint);
    }

    @Override
    public boolean wouldViolate(Constraint constraint, Hypothesis hypothesis) {
        return hypothesis.isActivation()
                && (activationOpen(constraint) || hypothesis.activationPending());
    }
}

package de.ur.service.constraint;

import de.ur.model.Constraint;
import de.ur.model.ConstraintStatus;
import de.ur.model.ConstraintType;
import de.ur.model.CorrelationCondition;
import de.ur.model.StatementType;
import de.ur.service.EplQueryHelper;
import jakarta.enterprise.context.ApplicationScoped;

import java.util.Set;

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
                    -> b=constraintStatus(type='TARGET', name='%1$s'%2$s)
                ]
                """.formatted(name, targetCorrelation(constraint));

        deploy(constraint, query, StatementType.FULFILLMENT, false);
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

        deploy(constraint, query, StatementType.PERMANENT_VIOLATION, true);
    }

    @Override
    public boolean wouldViolate(Constraint constraint, Hypothesis hypothesis) {
        return hypothesis.isActivation()
                && (constraint.getStatus() == ConstraintStatus.TEMPORARY_VIOLATION || hypothesis.activationPending());
    }

    @Override
    public boolean monitorsAfterFulfillment() {
        return true;
    }
}

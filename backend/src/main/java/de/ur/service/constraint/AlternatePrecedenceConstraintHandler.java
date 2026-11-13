package de.ur.service.constraint;

import de.ur.model.Constraint;
import de.ur.model.ConstraintType;
import de.ur.model.CorrelationCondition;
import de.ur.model.StatementType;
import de.ur.service.EplQueryHelper;
import jakarta.enterprise.context.ApplicationScoped;

import java.util.Set;

@ApplicationScoped
public class AlternatePrecedenceConstraintHandler extends BaseConstraintHandler {
    @Override
    public ConstraintType getType() {
        return ConstraintType.ALTERNATE_PRECEDENCE;
    }

    @Override
    public void createFulfillmentQuery(Constraint constraint) {
        String name = constraint.getName();
        String query = """
                SELECT b.id, b.name, b.type, b.timestamp as timestamp
                FROM PATTERN [every a=constraintStatus(type='ACTIVATION', name='%s') -> b=constraintStatus(type='TARGET', name='%s'%s)]
                """.formatted(name, name, targetCorrelation(constraint));

        deploy(constraint, query, StatementType.FULFILLMENT);
    }

    @Override
    public void createTemporaryViolationQuery(Constraint constraint) {
        String name = constraint.getName();
        String query = """
                SELECT id, name, type, timestamp
                FROM constraintStatus
                WHERE name = '%s' AND type = 'TARGET'
                """.formatted(name);

        deploy(constraint, query, StatementType.TEMPORARY_VIOLATION);
    }

    @Override
    public void createPermanentViolationQuery(Constraint constraint) {
        String name = constraint.getName();
        CorrelationCondition correlation = constraint.getCorrelationCondition();
        String sameInstance = EplQueryHelper.isCorrelationValid(correlation) && Set.of("=", "==").contains(correlation.operator())
                ? ", payload('%1$s') = c.payload('%1$s')".formatted(correlation.targetParam().replace("'", "''")) : "";

        String query = """
                SELECT b.id, b.name, b.type, b.timestamp as timestamp
                FROM PATTERN [every c=constraintStatus(type='TARGET', name='%1$s') -> (b=constraintStatus(type='TARGET', name='%1$s'%2$s) and not constraintStatus(type='ACTIVATION', name='%1$s'%3$s))]
                """.formatted(name, sameInstance, activationCorrelation(constraint, "c"));

        deploy(constraint, query, StatementType.PERMANENT_VIOLATION);

        String firstQuery = looksBack(constraint) ? lookBackQuery(constraint, "NOT ") : """
                SELECT b.id, b.name, b.type, b.timestamp as timestamp
                FROM PATTERN [b=constraintStatus(type='TARGET', name='%1$s') and not constraintStatus(type='ACTIVATION', name='%1$s')]
                """.formatted(name);

        deploy(constraint, firstQuery, StatementType.PERMANENT_VIOLATION);
    }

    @Override
    public boolean wouldViolate(Constraint constraint, Hypothesis hypothesis) {
        return hypothesis.isTarget() && (!hypothesis.activationPending()
                || constraint.getWithinPeriod() != null && !hypothesis.activationSeenWithin(constraint.getWithinPeriod()));
    }
}

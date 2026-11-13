package de.ur.service.constraint;

import de.ur.model.Constraint;
import de.ur.model.ConstraintType;
import de.ur.model.StatementType;
import de.ur.service.EsperService;
import jakarta.inject.Singleton;

@Singleton
public class PrecedenceConstraintHandler extends BaseConstraintHandler {
    PrecedenceConstraintHandler(EsperService esperService) {
        super(esperService);
    }

    @Override
    public ConstraintType getType() {
        return ConstraintType.PRECEDENCE;
    }

    @Override
    public void createFulfillmentQuery(Constraint constraint) {
        String name = constraint.getName();
        if (looksBack(constraint)) {
            deploy(constraint, lookBackQuery(constraint, ""), StatementType.FULFILLMENT);
            return;
        }
        String query = """
                SELECT b.id, b.name, b.type, b.timestamp as timestamp
                FROM PATTERN [every a=constraintStatus(type='ACTIVATION', name='%s') -> b=constraintStatus(type='TARGET', name='%s')]
                """.formatted(name, name);

        deploy(constraint, query, StatementType.FULFILLMENT);
    }

    @Override
    public void createTemporaryViolationQuery(Constraint constraint) {
        if (looksBack(constraint)) {
            return;
        }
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
        if (looksBack(constraint)) {
            deploy(constraint, lookBackQuery(constraint, "NOT "), StatementType.PERMANENT_VIOLATION);
            return;
        }
        String query = """
                SELECT b.id, b.name, b.type, b.timestamp as timestamp
                FROM PATTERN [b=constraintStatus(type='TARGET', name='%1$s') and not constraintStatus(type='ACTIVATION', name='%1$s')]
                """.formatted(name);

        deploy(constraint, query, StatementType.PERMANENT_VIOLATION);
    }

    @Override
    public boolean wouldViolate(Constraint constraint, Hypothesis hypothesis) {
        if (!hypothesis.isTarget()) {
            return false;
        }
        return constraint.getWithinPeriod() != null
                ? !hypothesis.activationSeenWithin(constraint.getWithinPeriod())
                : !hypothesis.activationSeen();
    }
}

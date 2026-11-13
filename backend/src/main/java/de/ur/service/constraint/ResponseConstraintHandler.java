package de.ur.service.constraint;

import de.ur.model.Constraint;
import de.ur.model.ConstraintType;
import de.ur.model.StatementType;
import de.ur.service.EsperService;
import jakarta.inject.Singleton;

@Singleton
public class ResponseConstraintHandler extends BaseConstraintHandler {
    ResponseConstraintHandler(EsperService esperService) {
        super(esperService);
    }

    @Override
    public ConstraintType getType() {
        return ConstraintType.RESPONSE;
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
        deployDeadline(constraint);
    }
}

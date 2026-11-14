package de.ur.service;

import com.espertech.esper.common.client.EventBean;
import com.espertech.esper.runtime.client.EPRuntime;
import com.espertech.esper.runtime.client.EPStatement;
import com.espertech.esper.runtime.client.UpdateListener;
import de.ur.model.Constraint;
import de.ur.model.ConstraintStatus;
import de.ur.model.StatementType;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

@Slf4j
public class GenericStatusUpdateListener implements UpdateListener {
    private static final Logger LATENCY = LoggerFactory.getLogger("de.ur.latency");

    private final Constraint constraint;
    private final ConstraintStatus statusToSet;
    private final EsperService esperService;
    private final StatementType statementType;

    public GenericStatusUpdateListener(Constraint constraint, ConstraintStatus statusToSet,
                                        EsperService esperService, StatementType statementType) {
        this.constraint = constraint;
        this.statusToSet = statusToSet;
        this.esperService = esperService;
        this.statementType = statementType;
    }

    @Override
    public void update(EventBean[] newEvents, EventBean[] oldEvents, EPStatement statement,
                       EPRuntime runtime) {
        if (newEvents == null || newEvents.length == 0) {
            return;
        }

        EventBean event = newEvents[0];

       if (LATENCY.isInfoEnabled() && event.get("timestamp") != null
            && this.statementType != StatementType.PERMANENT_VIOLATION) {
            long ingestNanos = (long) event.get("timestamp");
            double latencyMs = (System.nanoTime() - ingestNanos) / 1_000_000.0;
            LATENCY.info("LATENCY,{},{},{}", constraint.getName(), this.statementType, latencyMs);
        }

        log.debug("Reacting to '{}' for constraint '{}'", statusToSet, constraint.getName());
        constraint.updateStatus(statusToSet);
        esperService.markChanged();

        // In a final state no statement can change the status anymore. The detection statements stay:
        // they define the constraintStatus stream and drive auto-execute.
        ConstraintStatus status = constraint.getStatus();
        if (status == ConstraintStatus.PERMANENT_VIOLATION
                || status == ConstraintStatus.FULFILLED && constraint.isFulfillmentFinal()) {
            constraint.getEplStatements().forEach(s -> {
                if (s.type() != StatementType.ACTIVATION && s.type() != StatementType.TARGET) {
                    esperService.retire(s.deploymentId());
                }
            });
        }
    }
}

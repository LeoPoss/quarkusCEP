package de.ur.service;

import com.espertech.esper.common.client.EventBean;
import com.espertech.esper.runtime.client.EPRuntime;
import com.espertech.esper.runtime.client.EPStatement;
import com.espertech.esper.runtime.client.UpdateListener;
import de.ur.model.Constraint;
import de.ur.model.ConstraintStatus;
import de.ur.model.StatementType;
import lombok.extern.slf4j.Slf4j;

@Slf4j
public class GenericStatusUpdateListener implements UpdateListener {

    private final Constraint constraint;
    private final ConstraintStatus statusToSet;
    private final boolean removeOnUpdate;
    private final EsperService esperService;
    private final StatementType statementType;

    public GenericStatusUpdateListener(Constraint constraint, ConstraintStatus statusToSet,
                                        boolean removeOnUpdate, EsperService esperService,
                                        StatementType statementType) {
        this.constraint = constraint;
        this.statusToSet = statusToSet;
        this.removeOnUpdate = removeOnUpdate;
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

       if (event.get("timestamp") != null
            && this.statementType != StatementType.PERMANENT_VIOLATION) {
            long ingestNanos = (long) event.get("timestamp");
            double latencyMs = (System.nanoTime() - ingestNanos) / 1_000_000.0;
            log.info("LATENCY,{},{},{}", constraint.getName(), this.statementType, latencyMs);
        }

        log.info("Reacting to '{}' for constraint '{}'", statusToSet, constraint.getName());
        constraint.updateStatus(statusToSet);

        if (removeOnUpdate) {
            // TODO Check what can be removed and what can't
            constraint.getEplStatements().forEach(s -> {
                if (s.type() == StatementType.FULFILLMENT || s.type() == StatementType.PERMANENT_VIOLATION) {
                    esperService.retire(s.deploymentId());
                }
            });
        }
    }
}

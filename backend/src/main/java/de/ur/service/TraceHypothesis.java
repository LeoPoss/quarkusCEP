package de.ur.service;

import de.ur.model.Constraint;
import de.ur.model.ConstraintCondition;
import de.ur.model.CorrelationCondition;
import de.ur.model.Event;
import de.ur.model.Operator;
import de.ur.model.TraceEvent;
import de.ur.service.constraint.Hypothesis;
import lombok.extern.slf4j.Slf4j;

import java.util.List;
import java.util.Map;

/**
 * Trace facts for one constraint and one hypothetical next event.
 */
@Slf4j
final class TraceHypothesis implements Hypothesis {
    private final Constraint constraint;
    private final TraceIndex index;
    private final List<TraceEvent> trace;
    private final boolean activation;
    private final boolean target;
    private final Map<String, String> payload;
    private final SignalStateService signalStateService;
    private final CorrelationCondition correlation;

    TraceHypothesis(Constraint constraint, String event, TraceIndex index, Map<String, String> payload,
            SignalStateService signalStateService) {
        this.constraint = constraint;
        this.index = index;
        this.trace = index.trace;
        this.payload = payload;
        this.signalStateService = signalStateService;
        this.correlation = payload != null && EplQueryHelper.isCorrelationValid(constraint.getCorrelationCondition())
                ? constraint.getCorrelationCondition() : null;
        Event act = constraint.getActivationEvent();
        Event trg = constraint.getTargetEvent();
        boolean isAct = act != null && event.equals(act.name());
        boolean isTrg = trg != null && event.equals(trg.name());

        if (isAct && constraint.getActivationCondition() != null) {
            isAct = act instanceof Event.Signal
                    ? constraint.getActivationCondition().matches(signalStateService.get(act.name()))
                            && signalStateService.isTimerConditionMet(constraint.getName(), act.name(), constraint.getActivationCondition(), true)
                    : constraint.getActivationCondition().matches(payload);
        }
        if (isTrg && constraint.getTargetCondition() != null) {
            isTrg = trg instanceof Event.Signal
                    ? constraint.getTargetCondition().matches(signalStateService.get(trg.name()))
                            && signalStateService.isTimerConditionMet(constraint.getName(), trg.name(), constraint.getTargetCondition(), false)
                    : constraint.getTargetCondition().matches(payload);
        }
        this.activation = isAct;
        this.target = isTrg;
    }

    @Override
    public boolean isActivation() {
        return activation;
    }

    @Override
    public boolean isTarget() {
        return target;
    }

    @Override
    public boolean activationSeen() {
        return activationSeenSince(Long.MIN_VALUE);
    }

    private boolean correlatesAsActivation(TraceEvent event) {
        CorrelationCondition c = correlation;
        if (c == null) {
            return true;
        }
        return target ? compare(event.payload(), c.activationParam(), c.operator(), payload.get(c.targetParam()))
                : !isEquality(c) || compare(event.payload(), c.activationParam(), Operator.EQ, payload.get(c.activationParam()));
    }

    private boolean correlatesAsTarget(TraceEvent event) {
        CorrelationCondition c = correlation;
        if (c == null) {
            return true;
        }
        return target ? !isEquality(c) || compare(event.payload(), c.targetParam(), Operator.EQ, payload.get(c.targetParam()))
                : event.payload() != null && compare(payload, c.activationParam(), c.operator(), event.payload().get(c.targetParam()));
    }

    private static boolean isEquality(CorrelationCondition correlation) {
        return correlation.operator() == Operator.EQ;
    }

    private static boolean compare(Map<String, String> left, String param, Operator operator, String right) {
        return left != null && right != null && new ConstraintCondition(param, operator, right, null).matches(left);
    }

    @Override
    public boolean activationSeenWithin(long seconds) {
        long since = System.currentTimeMillis() - seconds * 1000;
        Event act = constraint.getActivationEvent();
        if (act instanceof Event.Signal && signalStateService.updatedAt(act.name()) < since) {
            return false;
        }
        return activationSeenSince(since);
    }

    private boolean activationSeenSince(long since) {
        Event act = constraint.getActivationEvent();
        if (act == null) {
            return false;
        }
        ConstraintCondition condition = constraint.getActivationCondition();
        if (act instanceof Event.Signal) {
            Map<String, String> state = signalStateService.get(act.name());
            return state != null && correlatesAsActivation(new TraceEvent(act.name(), state, 0))
                    && (condition == null || condition.matches(state)
                            && signalStateService.isTimerConditionMet(constraint.getName(), act.name(), condition, true));
        }
        return index.anyMatch(act.name(), event -> event.timestamp() >= since
                && isEventValid(event, condition) && correlatesAsActivation(event));
    }

    private boolean isValidActivation(TraceEvent event, Event act) {
        return event.eventType().equals(act.name()) && isEventValid(event, constraint.getActivationCondition())
                && correlatesAsActivation(event);
    }

    private boolean isEventValid(TraceEvent event, ConstraintCondition condition) {
        if (condition == null) {
            return true;
        }

        if (!condition.matches(event.payload())) {
            return false;
        }

        if (condition.timer() != null && condition.timer() > 0) {
            long now = System.currentTimeMillis();
            long requiredDelay = condition.timer() * 1000;
            long elapsed = now - event.timestamp();

            log.debug("Timer Check: eventType={}, timer={}s, elapsed={}ms, required={}ms",
                    event.eventType(), condition.timer(), elapsed, requiredDelay);

            if (elapsed < requiredDelay) {
                log.debug("  -> Timer NOT met.");
                return false;
            }
            log.debug("  -> Timer met.");
        }

        return true;
    }

    @Override
    public boolean lastTaskIsActivation() {
        Event act = constraint.getActivationEvent();
        if (act == null) {
            return false;
        }
        if (act instanceof Event.Signal) {
            return activationSeen();
        }
        return !trace.isEmpty() && isValidActivation(trace.getLast(), act);
    }

    @Override
    public boolean activationPending() {
        Event act = constraint.getActivationEvent();
        Event trg = constraint.getTargetEvent();
        if (act == null) {
            return false;
        }
        // Signals are not part of the trace, the current signal state stands in
        if (act instanceof Event.Signal) {
            return activationSeen();
        }
        for (int i = trace.size() - 1; i >= 0; i--) {
            if (i == trace.size() - 100 && !index.anyMatch(act.name(), event -> true)) {
                return false;
            }
            TraceEvent traceEvent = trace.get(i);
            if (isValidActivation(traceEvent, act)) {
                return true;
            }
            if (trg != null && traceEvent.eventType().equals(trg.name()) && isEventValid(traceEvent, constraint.getTargetCondition())
                    && correlatesAsTarget(traceEvent)) {
                return false;
            }
        }
        return false;
    }
}

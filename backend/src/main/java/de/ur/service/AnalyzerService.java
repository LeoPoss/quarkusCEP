package de.ur.service;

import de.ur.model.*;
import de.ur.dto.AllowedTaskResponse;
import de.ur.dto.FinishabilityResponse;
import de.ur.service.constraint.ConstraintHandlerFactory;
import de.ur.service.constraint.Hypothesis;
import jakarta.enterprise.context.ApplicationScoped;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import java.util.*;
import java.util.stream.Collectors;

import static de.ur.model.ConstraintStatus.*;
import static de.ur.model.ConstraintType.NOT_EXISTENCE;
import static de.ur.model.ConstraintType.NOT_RESPONSE;

@ApplicationScoped
@Slf4j
@RequiredArgsConstructor
public class AnalyzerService {
    private final ConstraintService constraintService;

    private final ConstraintHandlerFactory constraintHandlerFactory;

    private final SignalStateService signalStateService;

    public FinishabilityResponse checkFinishability(List<Constraint> constraints) {
        List<String> reasons = constraints.stream()
                .filter(constraint -> {
                    if (NOT_EXISTENCE.equals(constraint.getType()) || NOT_RESPONSE.equals(constraint.getType())) {
                        return PERMANENT_VIOLATION.equals(constraint.getStatus());
                    }
                    ConstraintStatus status = constraint.getStatus();
                    return PERMANENT_VIOLATION.equals(status) || TEMPORARY_VIOLATION.equals(status);
                })
                .map(constraint -> {
                    ConstraintStatus status = constraint.getStatus();
                    String state = PERMANENT_VIOLATION.equals(status) ? "permanently" : "temporarily";
                    return String.format("%s violated: %s (%s)", state, constraint.getName(), constraint.getType());
                })
                .toList();

        boolean canFinish = reasons.isEmpty();
        log.debug("Finishability check: canFinish={}, reasons.size={}", canFinish, reasons.size());
        return new FinishabilityResponse(canFinish, reasons);
    }

    public List<AllowedTaskResponse> analyzeAllowedTasks(List<Constraint> constraints, Set<String> possibleEvents,
            List<TraceEvent> trace, Map<String, String> candidatePayload) {
        if (constraints == null || possibleEvents == null || trace == null) {
            throw new IllegalArgumentException("Parameters cannot be null");
        }
        Map<String, String> payload = candidatePayload != null && !candidatePayload.isEmpty() ? candidatePayload
                : trace.isEmpty() ? null : trace.getLast().payload();
        return possibleEvents.stream().map(event -> {
            for (var constraint : constraints) {
                var handler = constraintHandlerFactory.getHandler(constraint.getType());
                ConstraintStatus status = getStatusOrInit(constraint);
                if (PERMANENT_VIOLATION.equals(status)
                        || (FULFILLED.equals(status) && constraint.isFulfillmentFinal())) {
                    continue;
                }
                if (handler.wouldViolate(constraint, new TraceHypothesis(constraint, event, trace, payload))) {
                    Map<String, String> conditions = describeConditions(constraint, event);
                    log.debug("  [!] Event '{}' is unsafe: violates {} ({}). Conditions: {}", event,
                            constraint.getName(), constraint.getType(), conditions);
                    return AllowedTaskResponse.unsafe(event, conditions, constraint.getName());
                }
            }

            log.debug("  [✓] Event '{}' is safe (no violations).", event);
            return AllowedTaskResponse.safe(event);
        }).collect(Collectors.toList());
    }

    private Map<String, String> describeConditions(Constraint constraint, String event) {
        Map<String, String> conditions = new HashMap<>();
        Event act = constraint.getActivationEvent();
        Event trg = constraint.getTargetEvent();
        ConstraintCondition actCond = constraint.getActivationCondition();
        ConstraintCondition trgCond = constraint.getTargetCondition();
        boolean isAct = act != null && event.equals(act.name());
        boolean isTrg = trg != null && event.equals(trg.name());

        if (isAct && actCond != null) {
            conditions.put(actCond.param(), describeCondition(act, actCond, false));
        }
        if (isTrg && trgCond != null) {
            conditions.put(trgCond.param(), describeCondition(trg, trgCond, false));
        }

        // Fallback: if no condition was captured on the triggering event side,
        // show the condition from the other side (e.g., Precedence where
        // target triggers but condition is on the activation event)
        if (conditions.isEmpty()) {
            if (isTrg && actCond != null) {
                String label = act != null ? act.name() + "." + actCond.param() : actCond.param();
                conditions.put(label, describeCondition(act, actCond, true));
            } else if (isAct && trgCond != null) {
                String label = trg != null ? trg.name() + "." + trgCond.param() : trgCond.param();
                conditions.put(label, describeCondition(trg, trgCond, false));
            }
        }
        return conditions;
    }

    private String describeCondition(Event event, ConstraintCondition cond, boolean withTimer) {
        String required = cond.operator() + " " + cond.value();
        if (event == null || event.type() != Event.EventType.SIGNAL) {
            return required;
        }
        Map<String, String> state = signalStateService.get(event.name());
        String current = state != null ? state.getOrDefault(cond.param(), "?") : "?";
        String duration = withTimer && cond.timer() != null && cond.timer() > 0 ? " for " + cond.timer() + "s" : "";
        return required + duration + " (current: " + current + ")";
    }

    private ConstraintStatus getStatusOrInit(Constraint constraint) {
        return constraint.getStatus() != null ? constraint.getStatus() : INIT;
    }

    private List<String> getEventNames(Event event) {
        if (event == null || event.name() == null) {
            return Collections.emptyList();
        }
        return List.of(event.name());
    }

    private boolean checkEventsWithConditions(List<TraceEvent> trace,
            List<String> eventsToFind,
            ConstraintCondition condition,
            Event eventInfo,
            String constraintName,
            boolean isActivation) {
        if (eventsToFind == null || eventsToFind.isEmpty()) {
            return false;
        }

        if (eventInfo != null && eventInfo.type() == Event.EventType.SIGNAL) {
            for (String eventName : eventsToFind) {
                Map<String, String> signalState = signalStateService.get(eventName);
                if (signalState != null) {
                    if (condition == null || 
                       (matchesCondition(condition, signalState) && 
                        signalStateService.isTimerConditionMet(constraintName, eventName, condition, isActivation))) {
                        return true;
                    }
                }
            }
            return false;
        }

        if (trace.isEmpty()) {
            return false;
        }

        for (TraceEvent event : trace) {
            if (eventsToFind.contains(event.eventType())) {
                if (condition != null) {
                    if (!isEventValid(event, condition)) {
                        continue;
                    }
                }
                return true;
            }
        }
        return false;
    }

    private boolean matchesCondition(ConstraintCondition condition, Map<String, String> payload) {
        return condition == null || condition.matches(payload);
    }

    private boolean isEventValid(TraceEvent event, ConstraintCondition condition) {
        if (condition == null) {
            return true;
        }

        if (!matchesCondition(condition, event.payload())) {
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

    /**
     * Trace facts for one constraint and one hypothetical next event.
     */
    private final class TraceHypothesis implements Hypothesis {
        private final Constraint constraint;
        private final List<TraceEvent> trace;
        private final boolean activation;
        private final boolean target;
        private final Map<String, String> payload;

        TraceHypothesis(Constraint constraint, String event, List<TraceEvent> trace, Map<String, String> payload) {
            this.constraint = constraint;
            this.trace = trace;
            this.payload = payload;
            Event act = constraint.getActivationEvent();
            Event trg = constraint.getTargetEvent();
            boolean isAct = act != null && event.equals(act.name());
            boolean isTrg = trg != null && event.equals(trg.name());

            if (isAct && constraint.getActivationCondition() != null) {
                isAct = act.type() == Event.EventType.SIGNAL
                        ? matchesCondition(constraint.getActivationCondition(), signalStateService.get(act.name()))
                                && signalStateService.isTimerConditionMet(constraint.getName(), act.name(), constraint.getActivationCondition(), true)
                        : matchesCondition(constraint.getActivationCondition(), payload);
            }
            if (isTrg && constraint.getTargetCondition() != null) {
                isTrg = trg.type() == Event.EventType.SIGNAL
                        ? matchesCondition(constraint.getTargetCondition(), signalStateService.get(trg.name()))
                                && signalStateService.isTimerConditionMet(constraint.getName(), trg.name(), constraint.getTargetCondition(), false)
                        : matchesCondition(constraint.getTargetCondition(), payload);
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
            return activationSeen(trace);
        }

        private boolean correlatesAsActivation(TraceEvent event) {
            CorrelationCondition c = constraint.getCorrelationCondition();
            if (!EplQueryHelper.isCorrelationValid(c) || payload == null) {
                return true;
            }
            return target ? compare(event.payload(), c.activationParam(), c.operator(), payload.get(c.targetParam()))
                    : !isEquality(c) || compare(event.payload(), c.activationParam(), "=", payload.get(c.activationParam()));
        }

        private boolean correlatesAsTarget(TraceEvent event) {
            CorrelationCondition c = constraint.getCorrelationCondition();
            if (!EplQueryHelper.isCorrelationValid(c) || payload == null) {
                return true;
            }
            return target ? !isEquality(c) || compare(event.payload(), c.targetParam(), "=", payload.get(c.targetParam()))
                    : event.payload() != null && compare(payload, c.activationParam(), c.operator(), event.payload().get(c.targetParam()));
        }

        private static boolean isEquality(CorrelationCondition correlation) {
            return Set.of("=", "==").contains(correlation.operator());
        }

        private boolean compare(Map<String, String> left, String param, String operator, String right) {
            return left != null && right != null && matchesCondition(new ConstraintCondition(param, operator, right, null), left);
        }

        @Override
        public boolean activationSeenWithin(long seconds) {
            long since = System.currentTimeMillis() - seconds * 1000;
            Event act = constraint.getActivationEvent();
            if (isSignal(act) && signalStateService.updatedAt(act.name()) < since) {
                return false;
            }
            return activationSeen(trace.stream().filter(event -> event.timestamp() >= since).toList());
        }

        private boolean isSignal(Event event) {
            return event != null && event.type() == Event.EventType.SIGNAL;
        }

        private boolean activationSeen(List<TraceEvent> trace) {
            Event act = constraint.getActivationEvent();
            if (isSignal(act) && !correlatesAsActivation(new TraceEvent(act.name(), signalStateService.get(act.name()), 0))) {
                return false;
            }
            return checkEventsWithConditions(trace.stream().filter(this::correlatesAsActivation).toList(), getEventNames(constraint.getActivationEvent()),
                    constraint.getActivationCondition(), constraint.getActivationEvent(), constraint.getName(), true);
        }

        @Override
        public boolean lastTaskIsActivation() {
            Event act = constraint.getActivationEvent();
            if (act == null) {
                return false;
            }
            if (act.type() == Event.EventType.SIGNAL) {
                return activationSeen();
            }
            if (trace.isEmpty()) {
                return false;
            }
            TraceEvent last = trace.getLast();
            return last.eventType().equals(act.name()) && isEventValid(last, constraint.getActivationCondition())
                    && correlatesAsActivation(last);
        }

        @Override
        public boolean activationPending() {
            Event act = constraint.getActivationEvent();
            Event trg = constraint.getTargetEvent();
            if (act == null) {
                return false;
            }
            // Signals are not part of the trace, the current signal state stands in
            if (act.type() == Event.EventType.SIGNAL) {
                return activationSeen();
            }
            for (int i = trace.size() - 1; i >= 0; i--) {
                TraceEvent traceEvent = trace.get(i);
                if (traceEvent.eventType().equals(act.name()) && isEventValid(traceEvent, constraint.getActivationCondition())
                        && correlatesAsActivation(traceEvent)) {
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
}

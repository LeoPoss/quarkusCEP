package de.ur.service;

import de.ur.model.*;
import de.ur.dto.AllowedTaskResponse;
import de.ur.dto.FinishabilityResponse;
import de.ur.service.constraint.ConstraintTemplates;
import jakarta.enterprise.context.ApplicationScoped;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import java.util.*;
import java.util.stream.Collectors;

import static de.ur.model.ConstraintStatus.*;
import static de.ur.model.ConstraintType.NOT_EXISTENCE;
import static de.ur.model.ConstraintType.NOT_PRECEDENCE;
import static de.ur.model.ConstraintType.NOT_RESPONSE;

@ApplicationScoped
@Slf4j
@RequiredArgsConstructor
public class AnalyzerService {
    private final ConstraintTemplates constraintTemplates;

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
        TraceIndex index = new TraceIndex(trace);
        Map<String, String> payload = candidatePayload != null && !candidatePayload.isEmpty() ? candidatePayload
                : index.trace.isEmpty() ? null : index.trace.getLast().payload();
        return possibleEvents.stream().map(event -> {
            for (var constraint : constraints) {
                ConstraintStatus status = constraint.getStatus();
                if (PERMANENT_VIOLATION.equals(status)
                        || (FULFILLED.equals(status) && constraint.isFulfillmentFinal())) {
                    continue;
                }
                if (constraintTemplates.wouldViolate(constraint, new TraceHypothesis(constraint, event, index, payload, signalStateService))) {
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
            conditions.put(actCond.param(), describeCondition(act, actCond, false, true));
        }
        if (isTrg && trgCond != null) {
            conditions.put(trgCond.param(), describeCondition(trg, trgCond, false, true));
        }

        // Fallback: if no condition was captured on the triggering event side,
        // show the condition from the other side (e.g., Precedence where
        // target triggers but condition is on the activation event)
        if (conditions.isEmpty()) {
            if (isTrg && actCond != null) {
                String label = act != null ? act.name() + "." + actCond.param() : actCond.param();
                // NOT_* blocks because the activation already happened: the current value is irrelevant
                boolean negative = NOT_RESPONSE.equals(constraint.getType()) || NOT_PRECEDENCE.equals(constraint.getType());
                conditions.put(label, describeCondition(act, actCond, true, !negative));
            } else if (isAct && trgCond != null) {
                String label = trg != null ? trg.name() + "." + trgCond.param() : trgCond.param();
                conditions.put(label, describeCondition(trg, trgCond, false, true));
            }
        }
        return conditions;
    }

    private String describeCondition(Event event, ConstraintCondition cond, boolean withTimer, boolean withCurrent) {
        String required = cond.operator().symbol() + " " + cond.value();
        if (!(event instanceof Event.Signal)) {
            return required;
        }
        Map<String, String> state = signalStateService.get(event.name());
        String current = state != null ? state.getOrDefault(cond.param(), "?") : "?";
        String duration = withTimer && cond.timer() != null && cond.timer() > 0 ? " for " + cond.timer() + "s" : "";
        return required + duration + (withCurrent ? " (current: " + current + ")" : "");
    }
}

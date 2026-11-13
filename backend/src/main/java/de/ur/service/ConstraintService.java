package de.ur.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import de.ur.model.*;
import de.ur.dto.ConstraintRequest;
import de.ur.service.constraint.ConstraintHandler;
import de.ur.service.constraint.ConstraintHandlerFactory;
import jakarta.enterprise.context.ApplicationScoped;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import java.util.ArrayList;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@ApplicationScoped
@Slf4j
@RequiredArgsConstructor
public class ConstraintService {

    private final ConstraintHandlerFactory constraintHandlerFactory;

    private final EsperService esperService;

    private final ObjectMapper objectMapper;

    private final TaskExecutorService taskExecutorService;

    @Getter
    private ConcurrentHashMap<String, Constraint> constraints = new ConcurrentHashMap<>();

    public Set<String> getKnownEvents() {
        return getConstraints().values().stream().flatMap(constraint -> Stream.of(constraint.getActivationEvent(), constraint.getTargetEvent())).filter(Objects::nonNull).filter(event -> event.type() == Event.EventType.TASK).map(Event::name).collect(Collectors.toSet());
    }

    public Set<String> getKnownSignals() {
        return getConstraints().values().stream().flatMap(constraint -> Stream.of(constraint.getActivationEvent(), constraint.getTargetEvent())).filter(Objects::nonNull).filter(event -> event.type() == Event.EventType.SIGNAL).map(Event::name).collect(Collectors.toSet());
    }

    public void resetConstraints() {
        constraints.clear();
    }

    public void setupConstraint(ConstraintType type, ConstraintRequest request) {
        String name = request.name();
        Long withinPeriod = request.timer();
        CorrelationCondition correlationCondition = request.correlationCondition();
        Event activationEvent = toEvent(request.activationEvent(), request.activationEventType());
        Event targetEvent = toEvent(request.targetEvent(), request.targetEventType());

        // Create default empty conditions if null
        ConstraintCondition safeActivationCondition = request.activationCondition() != null ? request.activationCondition() : new ConstraintCondition("", "", "", null);
        ConstraintCondition safeTargetCondition = request.targetCondition() != null ? request.targetCondition() : new ConstraintCondition("", "", "", null);

        ConstraintStatus status = type == ConstraintType.EXISTENCE ? ConstraintStatus.TEMPORARY_VIOLATION : ConstraintStatus.INIT;
        boolean autoExecute = Boolean.TRUE.equals(request.autoExecute());

        if (constraints.containsKey(name)) {
            throw new AlreadyExistsException("Constraint '" + name + "' already exists");
        }

        Constraint constraint = new Constraint(name, withinPeriod, new ArrayList<>(), activationEvent, EplQueryHelper.isConditionValid(safeActivationCondition) ? safeActivationCondition : null, targetEvent, EplQueryHelper.isConditionValid(safeTargetCondition) ? safeTargetCondition : null, correlationCondition, type, status, autoExecute, request.autoExecutePayload());
        var handler = constraintHandlerFactory.getHandler(type);

        // Registered only when every statement deployed, so no half-built constraint is ever visible
        try {
            deployStatements(handler, constraint, safeActivationCondition, safeTargetCondition);
        } catch (RuntimeException e) {
            constraint.getEplStatements().forEach(s -> esperService.retire(s.deploymentId()));
            throw e;
        }
        constraints.put(name, constraint);
    }

    private void deployStatements(ConstraintHandler handler, Constraint constraint, ConstraintCondition safeActivationCondition, ConstraintCondition safeTargetCondition) {
        Event activationEvent = constraint.getActivationEvent();
        Event targetEvent = constraint.getTargetEvent();

        // Only create activation detection query if activationEvent is provided
        if (activationEvent != null) {
            handler.createDetectionQuery(StatementType.ACTIVATION, constraint, activationEvent, safeActivationCondition);

            // Auto-execute: when activation fires, automatically inject the target event
            if (constraint.isAutoExecute() && targetEvent != null) {
                attachAutoExecute(constraint, safeTargetCondition);
            }
        }

        // Only create target detection query if targetEvent is provided
        if (targetEvent != null) {
            handler.createDetectionQuery(StatementType.TARGET, constraint, targetEvent, safeTargetCondition);
        }

        handler.createFulfillmentQuery(constraint);
        handler.createTemporaryViolationQuery(constraint);
        handler.createPermanentViolationQuery(constraint);
    }

    private static Event toEvent(String eventName, String eventType) {
        if (eventName == null || eventName.isBlank()) {
            return null;
        }
        return new Event(eventName, "task".equalsIgnoreCase(eventType) ? Event.EventType.TASK : Event.EventType.SIGNAL);
    }

    private void attachAutoExecute(Constraint constraint, ConstraintCondition targetCondition) {
        String name = constraint.getName();
        log.info("Setting up auto-execute for '{}': target='{}'", name, constraint.getTargetEvent().name());
        // Find the deployed ACTIVATION statement and attach a listener directly
        for (var s : constraint.getEplStatements()) {
            if (s.type() == StatementType.ACTIVATION) {
                var stmt = esperService.getRuntime().getDeploymentService()
                        .getStatement(s.deploymentId(), name + "_activation");
                if (stmt != null) {
                    stmt.addListener(new AutoExecuteListener(constraint, targetCondition, taskExecutorService, objectMapper));
                    log.info("Auto-execute listener attached for '{}'", name);
                } else {
                    log.warn("Could not find ACTIVATION statement for auto-execute '{}'", name);
                }
            }
        }
    }
}

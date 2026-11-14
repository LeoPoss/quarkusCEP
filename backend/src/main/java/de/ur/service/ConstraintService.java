package de.ur.service;

import tools.jackson.databind.ObjectMapper;
import de.ur.model.*;
import de.ur.dto.ConstraintRequest;
import de.ur.service.constraint.ConstraintTemplates;
import jakarta.enterprise.context.ApplicationScoped;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

@ApplicationScoped
@Slf4j
@RequiredArgsConstructor
public class ConstraintService {

    private final ConstraintTemplates constraintTemplates;

    private final EsperService esperService;

    private final ObjectMapper objectMapper;

    private final TaskExecutorService taskExecutorService;

    @Getter
    private ConcurrentHashMap<String, Constraint> constraints = new ConcurrentHashMap<>();

    @Getter
    private final Set<String> knownEvents = ConcurrentHashMap.newKeySet();

    private final Map<String, List<Constraint>> signalConstraints = new ConcurrentHashMap<>();

    public Set<String> getKnownSignals() {
        return signalConstraints.keySet();
    }

    public List<Constraint> getSignalConstraints(String signalName) {
        return signalConstraints.getOrDefault(signalName, List.of());
    }

    public void resetConstraints() {
        constraints.clear();
        knownEvents.clear();
        signalConstraints.clear();
    }

    public synchronized void setupConstraint(ConstraintType type, ConstraintRequest request) {
        String name = request.name();
        Event activationEvent = toEvent(request.activationEvent(), request.activationEventType());
        Event targetEvent = toEvent(request.targetEvent(), request.targetEventType());

        ConstraintCondition safeActivationCondition = request.activationCondition() != null ? request.activationCondition() : new ConstraintCondition("", null, "", null);
        ConstraintCondition safeTargetCondition = request.targetCondition() != null ? request.targetCondition() : new ConstraintCondition("", null, "", null);

        if (constraints.containsKey(name)) {
            throw new AlreadyExistsException("Constraint '" + name + "' already exists");
        }

        Constraint constraint = Constraint.builder()
                .name(name)
                .type(type)
                .status(type == ConstraintType.EXISTENCE ? ConstraintStatus.TEMPORARY_VIOLATION : ConstraintStatus.INIT)
                .withinPeriod(request.withinPeriod())
                .activationEvent(activationEvent)
                .activationCondition(EplQueryHelper.isConditionValid(safeActivationCondition) ? safeActivationCondition : null)
                .targetEvent(targetEvent)
                .targetCondition(EplQueryHelper.isConditionValid(safeTargetCondition) ? safeTargetCondition : null)
                .correlationCondition(EplQueryHelper.isCorrelationValid(request.correlationCondition()) ? request.correlationCondition() : null)
                .autoExecute(Boolean.TRUE.equals(request.autoExecute()))
                .autoExecutePayload(request.autoExecutePayload())
                .build();

        // Registered only when every statement deployed, so no half-built constraint is ever visible
        try {
            deployStatements(constraint, safeActivationCondition, safeTargetCondition);
        } catch (RuntimeException e) {
            constraint.getEplStatements().forEach(s -> esperService.retire(s.deploymentId()));
            throw e;
        }
        constraints.put(name, constraint);
        index(activationEvent, constraint);
        if (!Objects.equals(activationEvent, targetEvent)) {
            index(targetEvent, constraint);
        }
    }

    private void index(Event event, Constraint constraint) {
        switch (event) {
            case Event.Task task -> knownEvents.add(task.name());
            case Event.Signal signal ->
                    signalConstraints.computeIfAbsent(signal.name(), name -> new CopyOnWriteArrayList<>()).add(constraint);
            case null -> {
            }
        }
    }

    private void deployStatements(Constraint constraint, ConstraintCondition safeActivationCondition, ConstraintCondition safeTargetCondition) {
        Event activationEvent = constraint.getActivationEvent();
        Event targetEvent = constraint.getTargetEvent();

        if (activationEvent != null) {
            var activation = constraintTemplates.createDetectionQuery(StatementType.ACTIVATION, constraint, activationEvent, safeActivationCondition);

            if (constraint.isAutoExecute() && targetEvent != null) {
                log.info("Setting up auto-execute for '{}': target='{}'", constraint.getName(), targetEvent.name());
                activation.addListener(new AutoExecuteListener(constraint, safeTargetCondition, taskExecutorService, objectMapper));
            }
        }

        if (targetEvent != null) {
            constraintTemplates.createDetectionQuery(StatementType.TARGET, constraint, targetEvent, safeTargetCondition);
        }

        constraintTemplates.deployQueries(constraint);
    }

    private static Event toEvent(String eventName, String eventType) {
        if (eventName == null || eventName.isBlank()) {
            return null;
        }
        return "task".equalsIgnoreCase(eventType) ? new Event.Task(eventName) : new Event.Signal(eventName);
    }
}

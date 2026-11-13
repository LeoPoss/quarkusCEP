package de.ur.service;

import de.ur.model.Constraint;
import de.ur.model.ConstraintCondition;
import de.ur.model.Event;
import jakarta.enterprise.context.ApplicationScoped;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

@ApplicationScoped
@Slf4j
@RequiredArgsConstructor
public class SignalStateService {
    private final ConstraintService constraintService;

    private final Map<String, Map<String, String>> states = new ConcurrentHashMap<>();
    private final Map<String, Long> updatedAt = new ConcurrentHashMap<>();

    // Key: "constraintName:activation|target:signalName" -> timestamp since the timed condition holds
    private final Map<String, Long> conditionMetSince = new ConcurrentHashMap<>();

    public void update(String signalName, Map<String, String> payload) {
        if (signalName == null || payload == null) {
            return;
        }
        long now = System.currentTimeMillis();
        states.put(signalName, new HashMap<>(payload));
        updatedAt.put(signalName, now);
        log.debug("Updated signal state for '{}': {}", signalName, payload);

        for (Constraint constraint : constraintService.getConstraints().values()) {
            trackCondition(constraint.getName() + ":activation:" + signalName, constraint.getActivationEvent(),
                    constraint.getActivationCondition(), signalName, payload, now);
            trackCondition(constraint.getName() + ":target:" + signalName, constraint.getTargetEvent(),
                    constraint.getTargetCondition(), signalName, payload, now);
        }
    }

    private void trackCondition(String trackingKey, Event event, ConstraintCondition condition,
            String signalName, Map<String, String> payload, long now) {
        if (event == null || event.type() != Event.EventType.SIGNAL || !signalName.equals(event.name())
                || condition == null || condition.timer() == null || condition.timer() <= 0) {
            return;
        }
        if (condition.matches(payload)) {
            conditionMetSince.putIfAbsent(trackingKey, now);
        } else {
            conditionMetSince.remove(trackingKey);
        }
    }

    public Map<String, String> get(String signalName) {
        return states.get(signalName);
    }

    public Map<String, Map<String, String>> getAll() {
        return new HashMap<>(states);
    }

    public long updatedAt(String signalName) {
        return updatedAt.getOrDefault(signalName, 0L);
    }

    public boolean isTimerConditionMet(String constraintName, String signalName,
            ConstraintCondition condition, boolean isActivation) {
        if (condition == null || condition.timer() == null || condition.timer() <= 0) {
            return true;
        }
        Long since = conditionMetSince.get(constraintName + ":" + (isActivation ? "activation" : "target") + ":" + signalName);
        return since != null && System.currentTimeMillis() - since >= condition.timer() * 1000;
    }

    public void reset() {
        states.clear();
        updatedAt.clear();
        conditionMetSince.clear();
    }
}

package de.ur.service;

import de.ur.model.EnforcementRule;
import jakarta.enterprise.context.ApplicationScoped;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

@ApplicationScoped
@Slf4j
@RequiredArgsConstructor
public class EnforcementService {

    private final EsperService esperService;

    private final EventService eventService;

    private final Map<String, EnforcementRule> rules = new ConcurrentHashMap<>();
    private final Map<String, String> deploymentIds = new ConcurrentHashMap<>();

    public EnforcementRule createRule(String name, String signalType,
                                       String conditionParam, String conditionOperator, String conditionValue,
                                       long durationSeconds, String actionEventType) {
        for (String required : new String[]{name, signalType, conditionParam, conditionOperator, conditionValue, actionEventType}) {
            if (required == null || required.isBlank()) {
                throw new IllegalArgumentException("name, signalType, conditionParam, conditionOperator, "
                        + "conditionValue and actionEventType are required");
            }
        }
        if (rules.containsKey(name)) {
            throw new AlreadyExistsException("Enforcement rule '" + name + "' already exists");
        }

        EnforcementRule rule = new EnforcementRule(name, signalType, conditionParam,
                conditionOperator, conditionValue, durationSeconds, actionEventType, true, null);
        deployRule(rule);
        rules.put(name, rule);
        log.info("Enforcement rule '{}' created: if {} {} {} for {}s → {}",
                name, conditionParam, conditionOperator, conditionValue, durationSeconds, actionEventType);
        return rule;
    }

    private void deployRule(EnforcementRule rule) {
        String antiOp = EplQueryHelper.negateOperator(rule.getConditionOperator());
        String epl = String.format(
                "@name('enforcement-%s') " +
                "SELECT * FROM PATTERN [" +
                "  every a=GenericEvent(eventType='%s' AND cast(payload('%s'), double) %s %s)" +
                "  -> (timer:interval(%d sec) AND NOT " +
                "      b=GenericEvent(eventType='%s' AND cast(payload('%s'), double) %s %s))" +
                "]",
                rule.getName(),
                rule.getSignalType(), rule.getConditionParam(),
                rule.getConditionOperator(), rule.getConditionValue(),
                rule.getDurationSeconds(),
                rule.getSignalType(), rule.getConditionParam(),
                antiOp, rule.getConditionValue()
        );

        var statement = esperService.deployStatements("enforcement-" + rule.getName(), epl);
        String depId = statement.getDeploymentId();
        deploymentIds.put(rule.getName(), depId);

        statement.addListener((newEvents, oldEvents, s, r) -> {
            if (newEvents != null && newEvents.length > 0) {
                fireRule(rule);
            }
        });
    }

    private void fireRule(EnforcementRule rule) {
        log.info("Enforcement rule '{}' fired! Injecting: {}",
                rule.getName(), rule.getActionEventType());

        Map<String, String> payload = new HashMap<>();
        payload.put("source", "enforcement");
        payload.put("rule", rule.getName());

        eventService.ingest(rule.getActionEventType(), payload, true);
        rule.setLastFiredAt(System.currentTimeMillis());
    }

    public void removeRule(String name) {
        EnforcementRule rule = rules.remove(name);
        if (rule != null) {
            String depId = deploymentIds.remove(name);
            if (depId != null) {
                try { esperService.undeploy(depId); }
                catch (Exception e) { log.error("Failed to undeploy '{}': {}", name, e.getMessage()); }
            }
        }
    }

    public Collection<EnforcementRule> getRules() { return rules.values(); }
    public void reset() { for (String name : List.copyOf(rules.keySet())) removeRule(name); }
}

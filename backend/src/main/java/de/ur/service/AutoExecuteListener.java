package de.ur.service;

import com.espertech.esper.common.client.EventBean;
import com.espertech.esper.runtime.client.EPRuntime;
import com.espertech.esper.runtime.client.EPStatement;
import com.espertech.esper.runtime.client.UpdateListener;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import de.ur.model.Constraint;
import de.ur.model.ConstraintCondition;
import de.ur.model.GenericEvent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import java.util.HashMap;
import java.util.Map;

/**
 * Injects the target event of a constraint whenever its activation statement fires.
 */
@Slf4j
@RequiredArgsConstructor
public class AutoExecuteListener implements UpdateListener {
    private final Constraint constraint;
    private final ConstraintCondition targetCondition;
    private final TaskExecutorService taskExecutorService;
    private final ObjectMapper objectMapper;

    @Override
    public void update(EventBean[] newEvents, EventBean[] oldEvents, EPStatement statement, EPRuntime runtime) {
        if (newEvents == null || newEvents.length == 0) {
            return;
        }
        String name = constraint.getName();
        String targetName = constraint.getTargetEvent().name();

        Map<String, String> targetPayload = parseAndInterpolatePayload(
                constraint.getAutoExecutePayload(), extractTriggerPayload(newEvents[0]));

        // Add source=autoexecute and constraint name if not present
        targetPayload.putIfAbsent("source", "autoexecute");
        targetPayload.putIfAbsent("constraint", name);

        // If target condition param has been set in request, also make sure it exists
        if (targetCondition.param() != null && !targetCondition.param().isBlank()) {
            targetPayload.putIfAbsent(targetCondition.param(), targetCondition.value());
        }

        log.info("Auto-execute triggered for '{}': injecting '{}' with payload {}", name, targetName, targetPayload);

        try {
            taskExecutorService.executeTask(targetName, name, targetPayload);
        } catch (Exception ex) {
            log.error("Failed to execute task worker", ex);
        }
    }

    private Map<String, String> extractTriggerPayload(EventBean event) {
        Map<String, String> triggerPayload = new HashMap<>();
        try {
            Object underlying = event.getUnderlying();
            if (underlying instanceof Map<?, ?> map) {
                if (map.containsKey("t1")) {
                    Object t1Val = map.get("t1");
                    if (t1Val instanceof GenericEvent ge) {
                        triggerPayload = ge.getPayload();
                    } else if (t1Val instanceof Map<?, ?> t1Map) {
                        putNonNull(triggerPayload, t1Map);
                    }
                } else if (map.get("payload") instanceof Map<?, ?> pMap) {
                    putNonNull(triggerPayload, pMap);
                }
            } else if (underlying instanceof GenericEvent ge) {
                triggerPayload = ge.getPayload();
            }
        } catch (Exception ex) {
            log.warn("Failed to extract trigger event payload", ex);
        }
        return triggerPayload;
    }

    private static void putNonNull(Map<String, String> target, Map<?, ?> source) {
        for (Map.Entry<?, ?> e : source.entrySet()) {
            if (e.getValue() != null) target.put(e.getKey().toString(), e.getValue().toString());
        }
    }

    private Map<String, String> parseAndInterpolatePayload(String payloadStr, Map<String, String> triggerPayload) {
        Map<String, String> result = new HashMap<>();
        if (payloadStr == null || payloadStr.isBlank()) {
            return result;
        }

        String interpolated = payloadStr;
        if (triggerPayload != null) {
            for (Map.Entry<String, String> entry : triggerPayload.entrySet()) {
                String placeholder = "${" + entry.getKey() + "}";
                interpolated = interpolated.replace(placeholder, entry.getValue() != null ? entry.getValue() : "");
            }
        }
        interpolated = interpolated.replace("${timestamp}", String.valueOf(System.currentTimeMillis()));

        // Try JSON
        try {
            Map<String, Object> map = objectMapper.readValue(interpolated, new TypeReference<Map<String, Object>>() {});
            for (Map.Entry<String, Object> entry : map.entrySet()) {
                result.put(entry.getKey(), entry.getValue() != null ? entry.getValue().toString() : "");
            }
            return result;
        } catch (Exception e) {
            log.debug("Failed to parse payload as JSON, falling back to comma-separated format: {}", e.getMessage());
        }

        // Try comma-separated
        String[] pairs = interpolated.split(",");
        for (String pair : pairs) {
            String[] kv = pair.split("=");
            if (kv.length == 2) {
                result.put(kv[0].trim(), kv[1].trim());
            } else if (kv.length == 1 && !kv[0].isBlank()) {
                result.put(kv[0].trim(), "");
            }
        }
        return result;
    }
}

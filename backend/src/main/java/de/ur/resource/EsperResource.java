package de.ur.resource;

import com.espertech.esper.common.client.EventBean;
import com.espertech.esper.runtime.client.EPStatement;
import de.ur.model.GenericEvent;
import de.ur.service.AnalyzerService;
import de.ur.service.ConstraintService;
import de.ur.service.EnforcementService;
import de.ur.service.EsperService;
import de.ur.service.TaskExecutorService;
import de.ur.service.TraceService;
import jakarta.ws.rs.*;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import lombok.Setter;
import lombok.extern.slf4j.Slf4j;

import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

@Path("/esper")
@Produces(MediaType.APPLICATION_JSON)
@Consumes(MediaType.APPLICATION_JSON)
@Slf4j
@RequiredArgsConstructor
public class EsperResource {
    private final EsperService esperService;
    private final ConstraintService constraintService;
    private final AnalyzerService analyzerService;
    private final EnforcementService enforcementService;
    private final TraceService traceService;
    private final TaskExecutorService taskExecutorService;

    @GET
    public Response getDeployments() {
        return Response.ok(esperService.getRuntime().getDeploymentService().getDeployments()).build();
    }

    @GET
    @Path("/trace")
    public Response getTrace() {
        return Response.ok(traceService.getTrace()).build();
    }

    @GET
    @Path("/knownEvents")
    public Response getKnownEvents() {
        return Response.ok(constraintService.getKnownEvents()).build();
    }

    @GET
    @Path("/signals")
    public Response getSignalStates() {
        return Response.ok(analyzerService.getAllSignalStates()).build();
    }

    @POST
    @Path("/deploy")
    public Response deployStatement(DeployStatementRequest request) {
        EPStatement statements = esperService.deployStatements(UUID.randomUUID().toString(), request.getEplStatement());

        if (request.isAddListener()) {
            statements.addListener((newEvents, oldEvents, s, r) -> {
                if (newEvents != null) {
                    for (EventBean newEvent : newEvents) {
                        log.info("Event received: {}", newEvent.getUnderlying());
                    }
                }
            });
        }

        Map<String, String> response = new HashMap<>();
        response.put("deploymentId", statements.getDeploymentId());
        response.put("statementName", statements.getName());

        return Response.ok(response).build();
    }

    @POST
    @Path("/event")
    public Response sendEvent(Map<String, Object> event) {
        log.info("Received event: {}", event);
        processSingleEvent(event);
        return Response.ok(Map.of("status", "Event sent successfully")).build();
    }

    @POST
    @Path("/events/batch")
    public Response receiveEventBatch(List<Map<String, Object>> events) {
        if (events == null || events.isEmpty()) {
            throw new IllegalArgumentException("Event list cannot be null or empty");
        }
        log.debug("Received event batch of size: {}", events.size());
        for (Map<String, Object> event : events) {
            processSingleEvent(event);
        }
        return Response.ok(Map.of("status", "Batch of " + events.size() + " events sent successfully")).build();
    }

    private void processSingleEvent(Map<String, Object> event) {
        Map<String, String> payload = null;
        Object payloadObj = event.get("payload");

        if (payloadObj instanceof Map<?, ?> map) {
            payload = map.entrySet().stream()
                    .collect(Collectors.toMap(
                            e -> e.getKey().toString(),
                            e -> e.getValue() != null ? e.getValue().toString() : null
                    ));
        }

        String eventType = String.valueOf(event.get("eventType"));
        boolean isTask = constraintService.getKnownEvents().contains(eventType);
        GenericEvent genericEvent = new GenericEvent(
                UUID.randomUUID().toString(),
                eventType,
                System.nanoTime(),
                payload,
                isTask
        );

        if (isTask) {
            traceService.addToTrace(eventType, payload);
            traceService.logExecution("COMPLETE", "Manual UI", eventType, "Manually completed task '" + eventType + "'.", payload);
        }

        if (constraintService.getKnownSignals().contains(eventType)) {
            analyzerService.updateSignalState(eventType, payload);
        }

        esperService.sendEvent(genericEvent);
    }

    @POST
    @Path("/reset")
    public Response resetEsper() {
        // Rules and pending tasks first: both still refer to the old runtime
        enforcementService.reset();
        taskExecutorService.reset();
        esperService.reset();
        constraintService.resetConstraints();
        traceService.reset();
        analyzerService.resetSignalTracking();
        return Response.ok(Map.of(
                "status", "Esper engine has been reset and reinitialized",
                "timestamp", Instant.now()
        )).build();
    }

    @GET
    @Path("/execution-logs")
    public Response getExecutionLogs() {
        return Response.ok(traceService.getExecutionLogs()).build();
    }

    @GET
    @Path("/enforcement")
    public Response getEnforcementRules() {
        return Response.ok(enforcementService.getRules()).build();
    }

    @POST
    @Path("/enforcement")
    public Response createEnforcementRule(EnforcementRuleRequest request) {
        if (request.signalType == null || request.actionEventType == null) {
            throw new IllegalArgumentException("signalType and actionEventType are required");
        }
        var rule = enforcementService.createRule(
                request.name,
                request.signalType, request.conditionParam,
                request.conditionOperator, request.conditionValue,
                request.durationSeconds, request.actionEventType
        );
        return Response.ok(rule).build();
    }

    @DELETE
    @Path("/enforcement/{name}")
    public Response removeEnforcementRule(@PathParam("name") String name) {
        enforcementService.removeRule(name);
        return Response.ok(Map.of("status", "Rule removed")).build();
    }

    @Setter
    @Getter
    public static class DeployStatementRequest {
        private String eplStatement;
        private boolean addListener;
    }

    @Setter
    @Getter
    public static class EnforcementRuleRequest {
        private String name;
        private String signalType;
        private String conditionParam;
        private String conditionOperator;
        private String conditionValue;
        private long durationSeconds;
        private String actionEventType;
    }
}

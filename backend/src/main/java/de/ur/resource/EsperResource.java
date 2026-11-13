package de.ur.resource;

import com.espertech.esper.common.client.EventBean;
import com.espertech.esper.runtime.client.EPStatement;
import de.ur.dto.DeployStatementRequest;
import de.ur.dto.EnforcementRuleRequest;
import de.ur.dto.EventRequest;
import de.ur.service.ConstraintService;
import de.ur.service.EnforcementService;
import de.ur.service.EsperService;
import de.ur.service.EventService;
import de.ur.service.ResetService;
import de.ur.service.SignalStateService;
import de.ur.service.TraceService;
import jakarta.ws.rs.*;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Path("/esper")
@Produces(MediaType.APPLICATION_JSON)
@Consumes(MediaType.APPLICATION_JSON)
@Slf4j
@RequiredArgsConstructor
public class EsperResource {
    private final EsperService esperService;
    private final ConstraintService constraintService;
    private final SignalStateService signalStateService;
    private final EnforcementService enforcementService;
    private final TraceService traceService;
    private final ResetService resetService;
    private final EventService eventService;

    @GET
    public Response getDeployments() {
        return Response.ok(esperService.getDeploymentIds()).build();
    }

    @GET
    @Path("/trace")
    public Response getTrace() {
        return Response.ok(traceService.getTrace()).build();
    }

    @GET
    @Path("/known-events")
    public Response getKnownEvents() {
        return Response.ok(constraintService.getKnownEvents()).build();
    }

    @GET
    @Path("/signals")
    public Response getSignalStates() {
        return Response.ok(signalStateService.getAll()).build();
    }

    @POST
    @Path("/deploy")
    public Response deployStatement(DeployStatementRequest request) {
        EPStatement statements = esperService.deployStatements(UUID.randomUUID().toString(), request.eplStatement());

        if (request.addListener()) {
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
    public Response sendEvent(EventRequest event) {
        log.info("Received event: {}", event);
        validate(event);
        processSingleEvent(event);
        return Response.ok(Map.of("status", "Event sent successfully")).build();
    }

    @POST
    @Path("/events/batch")
    public Response receiveEventBatch(List<EventRequest> events) {
        if (events == null || events.isEmpty()) {
            throw new IllegalArgumentException("Event list cannot be null or empty");
        }
        log.debug("Received event batch of size: {}", events.size());
        events.forEach(EsperResource::validate);
        for (EventRequest event : events) {
            processSingleEvent(event);
        }
        return Response.ok(Map.of("status", "Batch of " + events.size() + " events sent successfully")).build();
    }

    private static void validate(EventRequest event) {
        if (event == null || event.eventType() == null || event.eventType().isBlank()) {
            throw new IllegalArgumentException("eventType is required");
        }
    }

    private void processSingleEvent(EventRequest event) {
        Map<String, String> payload = null;
        if (event.payload() != null) {
            payload = new HashMap<>();
            for (var entry : event.payload().entrySet()) {
                payload.put(entry.getKey(), entry.getValue() != null ? entry.getValue().toString() : null);
            }
        }

        String eventType = event.eventType();
        boolean isTask = constraintService.getKnownEvents().contains(eventType);
        if (isTask) {
            traceService.logExecution("COMPLETE", "Manual UI", eventType, "Manually completed task '" + eventType + "'.", payload);
        }

        if (constraintService.getKnownSignals().contains(eventType)) {
            signalStateService.update(eventType, payload);
        }

        eventService.ingest(eventType, payload, isTask);
    }

    @POST
    @Path("/reset")
    public Response resetEsper() {
        resetService.resetAll();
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
        var rule = enforcementService.createRule(
                request.name(),
                request.signalType(), request.conditionParam(),
                request.conditionOperator(), request.conditionValue(),
                request.durationSeconds(), request.actionEventType()
        );
        return Response.status(Response.Status.CREATED).entity(rule).build();
    }

    @DELETE
    @Path("/enforcement/{name}")
    public Response removeEnforcementRule(@PathParam("name") String name) {
        enforcementService.removeRule(name);
        return Response.ok(Map.of("status", "Rule removed")).build();
    }
}

package de.ur.resource;

import com.espertech.esper.common.client.EventBean;
import com.espertech.esper.runtime.client.EPStatement;
import de.ur.dto.DeployStatementRequest;
import de.ur.dto.EnforcementRuleRequest;
import de.ur.dto.EventRequest;
import de.ur.model.EnforcementRule;
import de.ur.model.ExecutionLogEntry;
import de.ur.model.TraceEvent;
import de.ur.service.ConstraintService;
import de.ur.service.EnforcementService;
import de.ur.service.EsperService;
import de.ur.service.EventIntakeService;
import de.ur.service.ResetService;
import de.ur.service.SignalStateService;
import de.ur.service.TraceService;
import jakarta.ws.rs.*;
import jakarta.ws.rs.core.MediaType;
import io.smallrye.mutiny.Multi;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.jboss.resteasy.reactive.RestResponse;
import org.jboss.resteasy.reactive.RestStreamElementType;

import java.time.Duration;
import java.time.Instant;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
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
    private final EventIntakeService eventIntakeService;

    @GET
    public String[] getDeployments() {
        return esperService.getDeploymentIds();
    }

    @GET
    @Path("/trace")
    public List<TraceEvent> getTrace() {
        return traceService.getTrace();
    }

    @GET
    @Path("/changes")
    @Produces(MediaType.SERVER_SENT_EVENTS)
    @RestStreamElementType(MediaType.TEXT_PLAIN)
    public Multi<Long> getChanges() {
        return Multi.createFrom().ticks().every(Duration.ofMillis(200))
                .onOverflow().drop()
                .map(tick -> esperService.getVersion())
                .skip().repetitions();
    }

    @GET
    @Path("/known-events")
    public Set<String> getKnownEvents() {
        return constraintService.getKnownEvents();
    }

    @GET
    @Path("/signals")
    public Map<String, Map<String, String>> getSignalStates() {
        return signalStateService.getAll();
    }

    @POST
    @Path("/deploy")
    public Map<String, String> deployStatement(DeployStatementRequest request) {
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

        return response;
    }

    @POST
    @Path("/event")
    public Map<String, String> sendEvent(EventRequest event) {
        log.debug("Received event: {}", event);
        validate(event);
        processSingleEvent(event);
        return Map.of("status", "Event sent successfully");
    }

    @POST
    @Path("/events/batch")
    public Map<String, String> receiveEventBatch(List<EventRequest> events) {
        if (events == null || events.isEmpty()) {
            throw new IllegalArgumentException("Event list cannot be null or empty");
        }
        log.debug("Received event batch of size: {}", events.size());
        events.forEach(EsperResource::validate);
        for (EventRequest event : events) {
            processSingleEvent(event);
        }
        return Map.of("status", "Batch of " + events.size() + " events sent successfully");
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

        eventIntakeService.receive(event.eventType(), payload);
    }

    @POST
    @Path("/reset")
    public Map<String, Object> resetEsper() {
        resetService.resetAll();
        return Map.of(
                "status", "Esper engine has been reset and reinitialized",
                "timestamp", Instant.now()
        );
    }

    @GET
    @Path("/execution-logs")
    public List<ExecutionLogEntry> getExecutionLogs() {
        return traceService.getExecutionLogs();
    }

    @GET
    @Path("/enforcement")
    public Collection<EnforcementRule> getEnforcementRules() {
        return enforcementService.getRules();
    }

    @POST
    @Path("/enforcement")
    public RestResponse<EnforcementRule> createEnforcementRule(EnforcementRuleRequest request) {
        var rule = enforcementService.createRule(
                request.name(),
                request.signalType(), request.conditionParam(),
                request.conditionOperator(), request.conditionValue(),
                request.durationSeconds(), request.actionEventType()
        );
        return RestResponse.status(RestResponse.Status.CREATED, rule);
    }

    @DELETE
    @Path("/enforcement/{name}")
    public Map<String, String> removeEnforcementRule(@PathParam("name") String name) {
        enforcementService.removeRule(name);
        return Map.of("status", "Rule removed");
    }
}

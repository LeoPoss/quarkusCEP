package de.ur.service;

import jakarta.enterprise.context.ApplicationScoped;
import lombok.RequiredArgsConstructor;

import java.util.Map;

@ApplicationScoped
@RequiredArgsConstructor
public class EventIntakeService {
    private final ConstraintService constraintService;
    private final SignalStateService signalStateService;
    private final TraceService traceService;
    private final EventService eventService;

    public void receive(String eventType, Map<String, String> payload) {
        boolean isTask = constraintService.getKnownEvents().contains(eventType);
        if (isTask) {
            traceService.logExecution("COMPLETE", "Manual UI", eventType, "Manually completed task '" + eventType + "'.", payload);
        }

        if (constraintService.getKnownSignals().contains(eventType)) {
            signalStateService.update(eventType, payload);
        }

        eventService.ingest(eventType, payload, isTask);
    }
}

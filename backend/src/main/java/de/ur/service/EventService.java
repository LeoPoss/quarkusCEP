package de.ur.service;

import de.ur.model.GenericEvent;
import jakarta.enterprise.context.ApplicationScoped;
import lombok.RequiredArgsConstructor;

import java.util.Map;
import java.util.UUID;

@ApplicationScoped
@RequiredArgsConstructor
public class EventService {
    private final TraceService traceService;
    private final EsperService esperService;

    public void ingest(String eventType, Map<String, String> payload, boolean task) {
        if (task) {
            traceService.addToTrace(eventType, payload);
        }
        esperService.sendEvent(new GenericEvent(UUID.randomUUID().toString(), eventType, System.nanoTime(), payload, task));
    }
}

package de.ur.service;

import de.ur.model.ExecutionLogEntry;
import de.ur.model.TraceEvent;
import jakarta.enterprise.context.ApplicationScoped;
import lombok.Getter;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

@ApplicationScoped
@Getter
public class TraceService {
    private final List<TraceEvent> trace = new CopyOnWriteArrayList<>();
    private final List<ExecutionLogEntry> executionLogs = new CopyOnWriteArrayList<>();

    public void addToTrace(String eventType, Map<String, String> payload) {
        trace.add(new TraceEvent(eventType, payload != null ? new HashMap<>(payload) : null, System.currentTimeMillis()));
    }

    public void logExecution(String type, String constraintName, String targetTask, String message, Map<String, String> payload) {
        executionLogs.add(new ExecutionLogEntry(System.currentTimeMillis(), type, constraintName, targetTask, message,
                payload != null ? new HashMap<>(payload) : null));
    }

    public void reset() {
        trace.clear();
        executionLogs.clear();
    }
}

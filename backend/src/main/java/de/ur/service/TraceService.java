package de.ur.service;

import de.ur.model.ExecutionLogEntry;
import de.ur.model.TraceEvent;
import jakarta.enterprise.context.ApplicationScoped;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@ApplicationScoped
public class TraceService {
    private final List<TraceEvent> trace = new ArrayList<>();
    private final List<ExecutionLogEntry> executionLogs = new ArrayList<>();

    public synchronized List<TraceEvent> getTrace() {
        return List.copyOf(trace);
    }

    public synchronized List<ExecutionLogEntry> getExecutionLogs() {
        return List.copyOf(executionLogs);
    }

    public synchronized void addToTrace(String eventType, Map<String, String> payload) {
        trace.add(new TraceEvent(eventType, payload != null ? new HashMap<>(payload) : null, System.currentTimeMillis()));
    }

    public synchronized void logExecution(String type, String constraintName, String targetTask, String message, Map<String, String> payload) {
        executionLogs.add(new ExecutionLogEntry(System.currentTimeMillis(), type, constraintName, targetTask, message,
                payload != null ? new HashMap<>(payload) : null));
    }

    public synchronized void reset() {
        trace.clear();
        executionLogs.clear();
    }
}

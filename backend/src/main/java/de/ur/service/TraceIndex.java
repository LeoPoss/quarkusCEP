package de.ur.service;

import de.ur.model.TraceEvent;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

final class TraceIndex {
    final List<TraceEvent> trace;
    private final Iterator<TraceEvent> unindexed;
    private final Map<String, List<TraceEvent>> byType = new HashMap<>();

    TraceIndex(List<TraceEvent> trace) {
        this.trace = List.copyOf(trace);
        this.unindexed = this.trace.iterator();
    }

    boolean anyMatch(String eventType, Predicate<TraceEvent> predicate) {
        for (TraceEvent event : byType.getOrDefault(eventType, List.of())) {
            if (predicate.test(event)) {
                return true;
            }
        }
        while (unindexed.hasNext()) {
            TraceEvent event = unindexed.next();
            byType.computeIfAbsent(event.eventType(), type -> new ArrayList<>()).add(event);
            if (event.eventType().equals(eventType) && predicate.test(event)) {
                return true;
            }
        }
        return false;
    }
}

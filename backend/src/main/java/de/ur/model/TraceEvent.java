package de.ur.model;

import java.util.Map;

public record TraceEvent(String eventType, Map<String, String> payload, long timestamp) {
}

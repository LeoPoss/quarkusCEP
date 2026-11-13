package de.ur.dto;

import java.util.Map;

public record EventRequest(String eventType, Map<String, Object> payload) {
}

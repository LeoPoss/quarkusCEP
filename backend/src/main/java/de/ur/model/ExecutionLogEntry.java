package de.ur.model;

import java.util.Map;

public record ExecutionLogEntry(long timestamp, String type, String constraintName, String targetTask,
                                String message, Map<String, String> payload) {
}

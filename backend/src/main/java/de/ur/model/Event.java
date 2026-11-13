package de.ur.model;

public record Event(String name, EventType type) {
    public enum EventType {
        SIGNAL,
        TASK
    }
}

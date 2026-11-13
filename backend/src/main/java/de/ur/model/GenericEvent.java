package de.ur.model;

import lombok.AllArgsConstructor;
import lombok.Data;

import java.util.Map;

@Data
@AllArgsConstructor
public class GenericEvent {
    private String id;
    private String eventType;
    private long timestamp;
    private Map<String, String> payload;
    // Known as task by at least one constraint; chain templates count only tasks as "next event"
    private boolean task;
}

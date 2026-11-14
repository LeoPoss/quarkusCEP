package de.ur.model;

import com.fasterxml.jackson.annotation.JsonProperty;

public sealed interface Event {
    String name();

    record Task(String name) implements Event {
        @JsonProperty
        public String type() {
            return "TASK";
        }
    }

    record Signal(String name) implements Event {
        @JsonProperty
        public String type() {
            return "SIGNAL";
        }
    }
}

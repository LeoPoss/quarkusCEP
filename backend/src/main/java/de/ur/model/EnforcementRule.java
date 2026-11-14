package de.ur.model;

import lombok.AllArgsConstructor;
import lombok.Data;

@Data
@AllArgsConstructor
public class EnforcementRule {
    private String name;
    private String signalType;
    private String conditionParam;
    private Operator conditionOperator;
    private String conditionValue;
    private long durationSeconds;
    private String actionEventType;
    private boolean active;
    private Long lastFiredAt;
}

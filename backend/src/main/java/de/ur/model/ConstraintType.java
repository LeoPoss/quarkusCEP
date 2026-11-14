package de.ur.model;

public enum ConstraintType {
    EXISTENCE,
    RESPONDED_EXISTENCE,
    RESPONSE,
    ALTERNATE_RESPONSE,
    CHAIN_RESPONSE,
    PRECEDENCE,
    ALTERNATE_PRECEDENCE,
    CHAIN_PRECEDENCE,
    NOT_RESPONSE,
    NOT_EXISTENCE, NOT_PRECEDENCE;

    public static ConstraintType fromString(String type) {
        for (ConstraintType constraintType : values()) {
            if (constraintType.name().replace("_", "").equalsIgnoreCase(type)) {
                return constraintType;
            }
        }
        throw new IllegalArgumentException("Unknown constraint type: " + type);
    }
}

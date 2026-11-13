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

    public boolean isFulfilledPermanent() {
        return switch (this) {
            case EXISTENCE, RESPONDED_EXISTENCE, NOT_EXISTENCE, PRECEDENCE -> true;
            default -> false;
        };
    }
}
package de.ur.model;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;

public enum Operator {
    EQ("="), NE("!="), LT("<"), GT(">"), LE("<="), GE(">=");

    private final String symbol;

    Operator(String symbol) {
        this.symbol = symbol;
    }

    @JsonCreator
    public static Operator parse(String symbol) {
        if (symbol == null || symbol.isBlank()) {
            return null;
        }
        if ("==".equals(symbol)) {
            return EQ;
        }
        for (Operator operator : values()) {
            if (operator.symbol.equals(symbol)) {
                return operator;
            }
        }
        throw new IllegalArgumentException("Unsupported operator: " + symbol);
    }

    @JsonValue
    public String symbol() {
        return symbol;
    }

    public Operator negate() {
        return switch (this) {
            case EQ -> NE;
            case NE -> EQ;
            case LT -> GE;
            case GE -> LT;
            case GT -> LE;
            case LE -> GT;
        };
    }

    public boolean isNumeric() {
        return this != EQ && this != NE;
    }

    public boolean test(String actual, String expected) {
        if (!isNumeric()) {
            return actual.equals(expected) == (this == EQ);
        }
        try {
            double left = Double.parseDouble(actual);
            double right = Double.parseDouble(expected);
            return switch (this) {
                case LT -> left < right;
                case GT -> left > right;
                case LE -> left <= right;
                default -> left >= right;
            };
        } catch (NumberFormatException e) {
            return false;
        }
    }
}

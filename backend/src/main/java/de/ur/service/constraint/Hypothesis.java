package de.ur.service.constraint;

/**
 * The trace so far plus one hypothetical next task event, as seen by one constraint.
 */
public interface Hypothesis {
    /** The hypothetical event is a matching activation. */
    boolean isActivation();

    /** The hypothetical event is a matching target. */
    boolean isTarget();

    /** A matching activation occurred anywhere before. */
    boolean activationSeen();

    /** A matching activation occurred at most the given number of seconds ago. */
    boolean activationSeenWithin(long seconds);

    /** The latest task in the trace is a matching activation. */
    boolean lastTaskIsActivation();

    /** A matching activation occurred and no matching target followed it yet. */
    boolean activationPending();
}

package de.ur.service.constraint;

import com.espertech.esper.runtime.client.EPStatement;
import de.ur.model.Constraint;
import de.ur.model.ConstraintCondition;
import de.ur.model.ConstraintStatus;
import de.ur.model.ConstraintType;
import de.ur.model.CorrelationCondition;
import de.ur.model.EplStatement;
import de.ur.model.Event;
import de.ur.model.Operator;
import de.ur.model.StatementType;
import de.ur.service.EsperService;
import de.ur.service.EplQueryHelper;
import de.ur.service.GenericStatusUpdateListener;
import jakarta.enterprise.context.ApplicationScoped;
import lombok.RequiredArgsConstructor;

import java.util.ArrayList;
import java.util.List;
import java.util.StringJoiner;
import java.util.function.BiPredicate;
import java.util.function.Consumer;

import static de.ur.model.StatementType.ACTIVATION;
import static de.ur.model.StatementType.FULFILLMENT;
import static de.ur.model.StatementType.PERMANENT_VIOLATION;
import static de.ur.model.StatementType.TARGET;
import static de.ur.model.StatementType.TEMPORARY_VIOLATION;

@ApplicationScoped
@RequiredArgsConstructor
public class ConstraintTemplates {
    private static final Consumer<Constraint> NONE = constraint -> { };
    private static final BiPredicate<Constraint, Hypothesis> NEVER = (constraint, hypothesis) -> false;

    private final EsperService esperService;

    private record Template(Consumer<Constraint> fulfillment, Consumer<Constraint> temporaryViolation,
                            Consumer<Constraint> permanentViolation, BiPredicate<Constraint, Hypothesis> wouldViolate) {
    }

    private Template template(ConstraintType type) {
        Consumer<Constraint> answered = c -> deploy(c, answeredQuery(c, false), FULFILLMENT);
        Consumer<Constraint> openOnActivation = c -> deploy(c, statusQuery(c, ACTIVATION), TEMPORARY_VIOLATION);
        Consumer<Constraint> openOnTarget = c -> deploy(c, statusQuery(c, TARGET), TEMPORARY_VIOLATION);

        return switch (type) {
            case EXISTENCE -> new Template(
                    c -> deploy(c, statusQuery(c, TARGET), FULFILLMENT),
                    c -> {
                        deployFirstDeadline(c, PERMANENT_VIOLATION);
                        activationOnFirstEvent(c);
                    },
                    NONE,
                    NEVER);
            case NOT_EXISTENCE -> new Template(
                    c -> deployFirstDeadline(c, FULFILLMENT),
                    this::activationOnFirstEvent,
                    c -> deploy(c, statusQuery(c, TARGET), PERMANENT_VIOLATION),
                    (c, h) -> h.isTarget());
            case RESPONDED_EXISTENCE -> new Template(
                    this::respondedExistenceFulfillment,
                    this::respondedExistenceTemporaryViolation,
                    c -> deployDeadline(c, TEMPORARY_VIOLATION, PERMANENT_VIOLATION),
                    NEVER);
            case RESPONSE -> new Template(
                    answered,
                    openOnActivation,
                    this::deployDeadline,
                    NEVER);
            case ALTERNATE_RESPONSE -> new Template(
                    answered,
                    openOnActivation,
                    this::alternateResponsePermanentViolation,
                    (c, h) -> h.isActivation() && (activationOpen(c) || h.activationPending()));
            case CHAIN_RESPONSE -> new Template(
                    answered,
                    openOnActivation,
                    this::chainResponsePermanentViolation,
                    (c, h) -> c.getStatus() == ConstraintStatus.TEMPORARY_VIOLATION && !(h.isTarget()
                            && (c.getCorrelationCondition() == null || h.lastTaskIsActivation())));
            case PRECEDENCE -> new Template(
                    this::precedenceFulfillment,
                    c -> {
                        if (!looksBack(c)) {
                            openOnTarget.accept(c);
                        }
                    },
                    this::precedencePermanentViolation,
                    (c, h) -> h.isTarget() && !activationSeen(c, h));
            case ALTERNATE_PRECEDENCE -> new Template(
                    answered,
                    openOnTarget,
                    this::alternatePrecedencePermanentViolation,
                    (c, h) -> h.isTarget() && (!h.activationPending()
                            || c.getWithinPeriod() != null && !h.activationSeenWithin(c.getWithinPeriod())));
            case CHAIN_PRECEDENCE -> new Template(
                    answered,
                    openOnTarget,
                    this::chainPrecedencePermanentViolation,
                    (c, h) -> h.isTarget() && !(h.lastTaskIsActivation()
                            && (c.getWithinPeriod() == null || h.activationSeenWithin(c.getWithinPeriod()))));
            case NOT_RESPONSE -> new Template(
                    c -> deployDeadline(c, ACTIVATION, FULFILLMENT),
                    openOnActivation,
                    c -> deploy(c, answeredQuery(c, true), PERMANENT_VIOLATION),
                    (c, h) -> h.isTarget()
                            && (c.getWithinPeriod() == null && activationOpen(c) || activationSeen(c, h)));
            case NOT_PRECEDENCE -> new Template(
                    c -> deploy(c, statusQuery(c, TARGET), FULFILLMENT),
                    NONE,
                    c -> deploy(c, answeredQuery(c, true), PERMANENT_VIOLATION),
                    (c, h) -> h.isTarget() && activationSeen(c, h));
        };
    }

    public void deployQueries(Constraint constraint) {
        Template template = template(constraint.getType());
        template.fulfillment().accept(constraint);
        template.temporaryViolation().accept(constraint);
        template.permanentViolation().accept(constraint);
    }

    /**
     * Whether the hypothetical next event would permanently violate the constraint.
     * Must mirror the permanent violation query of the template.
     */
    public boolean wouldViolate(Constraint constraint, Hypothesis hypothesis) {
        return template(constraint.getType()).wouldViolate().test(constraint, hypothesis);
    }

    public EPStatement createDetectionQuery(StatementType type, Constraint constraint, Event event, ConstraintCondition condition) {
        String name = constraint.getName();
        CorrelationCondition correlation = constraint.getCorrelationCondition();
        if (condition.timer() == null) {
            StringJoiner selectClause = new StringJoiner(", ");
            selectClause.add("id");
            selectClause.add("'" + name + "' as name");
            selectClause.add("'" + type + "' as type");
            selectClause.add("timestamp as timestamp");
            selectClause.add("payload as payload");

            String query = "INSERT INTO constraintStatus SELECT " + selectClause + " FROM GenericEvent";

            List<String> conditions = new ArrayList<>();

            conditions.add("eventType = '" + event.name() + "'");

            if (EplQueryHelper.isConditionValid(condition)) {
                conditions.add(EplQueryHelper.toEplCondition(condition));
            }

            if (type == ACTIVATION && EplQueryHelper.isCorrelationValid(correlation)) {
                String existenceCheck = "payload('" + correlation.activationParam() + "') IS NOT NULL";
                conditions.add(existenceCheck);
            }

            query += " WHERE " + String.join(" AND ", conditions);

            return deploy(constraint, query, type);
        } else {
            StringJoiner selectClause = new StringJoiner(", ");
            selectClause.add("t1.id AS id");
            selectClause.add("'" + name + "' AS name");
            selectClause.add("'" + type + "' AS type");
            selectClause.add("t1.timestamp AS timestamp");
            selectClause.add("t1.payload AS payload");

            String query = "INSERT INTO constraintStatus SELECT " + selectClause + " FROM pattern [";

            List<String> patternConditions = new ArrayList<>();

            patternConditions.add("eventType = '" + event.name() + "'");

            if (EplQueryHelper.isConditionValid(condition)) {
                patternConditions.add(EplQueryHelper.toEplCondition(condition));
            }

            if (type == ACTIVATION && EplQueryHelper.isCorrelationValid(correlation)) {
                String existenceCheck = "payload('" + correlation.activationParam() + "') IS NOT NULL";
                patternConditions.add(existenceCheck);
            }

            query += "every t1 = GenericEvent(" + String.join(", ", patternConditions) + ")";

            if (EplQueryHelper.isConditionValid(condition)) {
                String negatedCondition = negateCondition(condition);
                query += " -> (timer:interval(" + condition.timer() + " sec) ";
                query += "and not GenericEvent(eventType = '" + event.name() + "', " + negatedCondition + "))";
            } else {
                query += " -> timer:interval(" + condition.timer() + " sec)";
            }

            query += "]";

            return deploy(constraint, query, type);
        }

    }

    private void activationOnFirstEvent(Constraint constraint) {
        String query = """
                INSERT INTO constraintStatus
                SELECT '%s' as name, 'ACTIVATION' as type
                FROM PATTERN [
                     a=GenericEvent() -> timer:interval(0 sec)
                 ];""".formatted(constraint.getName());

        deploy(constraint, query, TEMPORARY_VIOLATION);
    }

    private void respondedExistenceFulfillment(Constraint constraint) {
        String name = constraint.getName();
        if (looksBack(constraint)) {
            deploy(constraint, "SELECT a.id, a.name, a.type, a.timestamp as timestamp "
                    + fromLookBack(constraint, "a", ""), FULFILLMENT);

            String within = constraint.getWithinPeriod() != null
                    ? " where timer:within(%d sec)".formatted(constraint.getWithinPeriod()) : "";
            String answered = """
                    SELECT b.id, b.name, b.type, b.timestamp as timestamp
                    FROM pattern [
                        every a=constraintStatus(type='TEMPORARY_VIOLATION', name='%1$s')
                        -> (b=constraintStatus(type='TARGET', name='%1$s'%2$s)%3$s)
                    ]
                    """.formatted(name, targetCorrelation(constraint), within);

            deploy(constraint, answered, FULFILLMENT);
            return;
        }
        String query = """
                SELECT a.id, a.name, a.type, a.timestamp as timestamp
                FROM pattern [
                    every (
                        b=constraintStatus(type='TARGET', name='%1$s')
                        -> a=constraintStatus(type='ACTIVATION', name='%1$s')
                    )
                ]
                """.formatted(name);

        deploy(constraint, query, FULFILLMENT);


        deploy(constraint, answeredQuery(constraint, false), FULFILLMENT);
    }

    private void respondedExistenceTemporaryViolation(Constraint constraint) {
        String query = looksBack(constraint)
                ? "INSERT INTO constraintStatus SELECT a.id as id, a.name as name, 'TEMPORARY_VIOLATION' as type, "
                        + "a.timestamp as timestamp, a.payload as payload " + fromLookBack(constraint, "a", "NOT ")
                : statusQuery(constraint, ACTIVATION);

        deploy(constraint, query, TEMPORARY_VIOLATION);
    }

    private void alternateResponsePermanentViolation(Constraint constraint) {
        String name = constraint.getName();
        // With an equality correlation only an activation of the same instance competes
        CorrelationCondition correlation = constraint.getCorrelationCondition();
        String sameInstance = EplQueryHelper.isCorrelationValid(correlation) && correlation.operator() == Operator.EQ
                ? ", payload('%1$s') = a.payload('%1$s')".formatted(correlation.activationParam().replace("'", "''")) : "";

        // Second activation before the correlating target of the first one
        String query = """
                SELECT c.id, c.name, c.type, c.timestamp as timestamp
                FROM pattern [
                    every a=constraintStatus(type='ACTIVATION', name='%1$s')
                    -> (c=constraintStatus(type='ACTIVATION', name='%1$s'%3$s)
                        and not constraintStatus(type='TARGET', name='%1$s'%2$s))
                ]
                """.formatted(name, targetCorrelation(constraint), sameInstance);

        deploy(constraint, query, PERMANENT_VIOLATION);
        deployDeadline(constraint);
    }

    private void chainResponsePermanentViolation(Constraint constraint) {
        String name = constraint.getName();
        if (constraint.getTargetEvent() == null) {
            return;
        }
        String targetMatch = eventMatch("b", constraint.getTargetEvent(), constraint.getTargetCondition());
        if (EplQueryHelper.isCorrelationValid(constraint.getCorrelationCondition())) {
            targetMatch += " AND " + EplQueryHelper.toEplCorrelation(constraint.getCorrelationCondition());
        }

        // Next task after the activation is no matching target
        String query = """
                SELECT b.id as id, b.timestamp as timestamp
                FROM PATTERN [every a=constraintStatus(type='ACTIVATION', name='%s') -> b=GenericEvent(task=true)]
                WHERE NOT coalesce(%s, false)
                """.formatted(name, targetMatch);

        deploy(constraint, query, PERMANENT_VIOLATION);
        deployDeadline(constraint);
    }

    private void precedenceFulfillment(Constraint constraint) {
        String name = constraint.getName();
        if (looksBack(constraint)) {
            deploy(constraint, lookBackQuery(constraint, ""), FULFILLMENT);
            return;
        }
        String query = """
                SELECT b.id, b.name, b.type, b.timestamp as timestamp
                FROM PATTERN [every a=constraintStatus(type='ACTIVATION', name='%s') -> b=constraintStatus(type='TARGET', name='%s')]
                """.formatted(name, name);

        deploy(constraint, query, FULFILLMENT);
    }

    private void precedencePermanentViolation(Constraint constraint) {
        String name = constraint.getName();
        if (looksBack(constraint)) {
            deploy(constraint, lookBackQuery(constraint, "NOT "), PERMANENT_VIOLATION);
            return;
        }
        String query = """
                SELECT b.id, b.name, b.type, b.timestamp as timestamp
                FROM PATTERN [b=constraintStatus(type='TARGET', name='%1$s') and not constraintStatus(type='ACTIVATION', name='%1$s')]
                """.formatted(name);

        deploy(constraint, query, PERMANENT_VIOLATION);
    }

    private void alternatePrecedencePermanentViolation(Constraint constraint) {
        String name = constraint.getName();
        CorrelationCondition correlation = constraint.getCorrelationCondition();
        String sameInstance = EplQueryHelper.isCorrelationValid(correlation) && correlation.operator() == Operator.EQ
                ? ", payload('%1$s') = c.payload('%1$s')".formatted(correlation.targetParam().replace("'", "''")) : "";

        String query = """
                SELECT b.id, b.name, b.type, b.timestamp as timestamp
                FROM PATTERN [every c=constraintStatus(type='TARGET', name='%1$s') -> (b=constraintStatus(type='TARGET', name='%1$s'%2$s) and not constraintStatus(type='ACTIVATION', name='%1$s'%3$s))]
                """.formatted(name, sameInstance, activationCorrelation(constraint, "c"));

        deploy(constraint, query, PERMANENT_VIOLATION);

        String firstQuery = looksBack(constraint) ? lookBackQuery(constraint, "NOT ") : """
                SELECT b.id, b.name, b.type, b.timestamp as timestamp
                FROM PATTERN [b=constraintStatus(type='TARGET', name='%1$s') and not constraintStatus(type='ACTIVATION', name='%1$s')]
                """.formatted(name);

        deploy(constraint, firstQuery, PERMANENT_VIOLATION);
    }

    private void chainPrecedencePermanentViolation(Constraint constraint) {
        if (constraint.getActivationEvent() == null || constraint.getTargetEvent() == null) {
            return;
        }
        String activationMatch = eventMatch("a", constraint.getActivationEvent(), constraint.getActivationCondition());
        if (EplQueryHelper.isCorrelationValid(constraint.getCorrelationCondition())) {
            activationMatch += " AND " + EplQueryHelper.toEplCorrelation(constraint.getCorrelationCondition());
        }
        if (constraint.getWithinPeriod() != null) {
            // GenericEvent timestamps are nanoseconds
            activationMatch += " AND b.timestamp - a.timestamp <= %dL".formatted(constraint.getWithinPeriod() * 1_000_000_000L);
        }
        String targetMatch = eventMatch("b", constraint.getTargetEvent(), constraint.getTargetCondition());

        // Target directly after a task that is no matching activation
        String query = """
                SELECT b.id as id, b.timestamp as timestamp
                FROM PATTERN [every a=GenericEvent(task=true) -> b=GenericEvent(task=true)]
                WHERE %s AND NOT coalesce(%s, false)
                """.formatted(targetMatch, activationMatch);

        deploy(constraint, query, PERMANENT_VIOLATION);

        // Target as the very first task
        String firstQuery = """
                SELECT b.id as id, b.timestamp as timestamp
                FROM PATTERN [b=GenericEvent(task=true)]
                WHERE %s
                """.formatted(targetMatch);

        deploy(constraint, firstQuery, PERMANENT_VIOLATION);
    }

    private static boolean activationSeen(Constraint constraint, Hypothesis hypothesis) {
        return constraint.getWithinPeriod() != null
                ? hypothesis.activationSeenWithin(constraint.getWithinPeriod())
                : hypothesis.activationSeen();
    }

    /**
     * Filter part for a target that has to correlate with the activation tagged "a"; empty without correlation.
     * As part of the filter, a target that does not correlate is skipped instead of ending the match.
     */
    private String targetCorrelation(Constraint constraint) {
        CorrelationCondition correlation = constraint.getCorrelationCondition();
        return EplQueryHelper.isCorrelationValid(correlation)
                ? ", " + EplQueryHelper.toEplCorrelation(correlation, "a.", "") : "";
    }

    private static boolean activationOpen(Constraint constraint) {
        return constraint.getStatus() == ConstraintStatus.TEMPORARY_VIOLATION
                && !EplQueryHelper.isCorrelationValid(constraint.getCorrelationCondition());
    }

    private String statusQuery(Constraint constraint, StatementType type) {
        return """
                SELECT id, name, type, timestamp
                FROM constraintStatus
                WHERE name = '%s' AND type = '%s'
                """.formatted(constraint.getName(), type);
    }

    private String answeredQuery(Constraint constraint, boolean timeCondition) {
        String within = timeCondition && constraint.getWithinPeriod() != null
                ? " where timer:within(%d sec)".formatted(constraint.getWithinPeriod()) : "";
        return """
                SELECT b.id, b.name, b.type, b.timestamp as timestamp
                FROM PATTERN [
                    every a=constraintStatus(type='ACTIVATION', name='%1$s')
                    -> (b=constraintStatus(type='TARGET', name='%1$s'%2$s)%3$s)
                ]
                """.formatted(constraint.getName(), targetCorrelation(constraint), within);
    }

    private static boolean looksBack(Constraint constraint) {
        return constraint.getWithinPeriod() != null || constraint.getCorrelationCondition() != null;
    }

    private String lookBackQuery(Constraint constraint, String negation) {
        return "SELECT b.id, b.name, b.type, b.timestamp as timestamp " + fromLookBack(constraint, "b", negation);
    }

    private String fromLookBack(Constraint constraint, String alias, String negation) {
        CorrelationCondition correlation = constraint.getCorrelationCondition();
        String window = constraint.getWithinPeriod() != null
                ? "#time(%d sec)".formatted(constraint.getWithinPeriod()) : "#keepall";
        String correlationFilter = EplQueryHelper.isCorrelationValid(correlation)
                ? " WHERE " + EplQueryHelper.toEplCorrelation(correlation) : "";
        boolean target = alias.equals("b");
        return """
                FROM constraintStatus(type='%2$s', name='%1$s') as %3$s
                WHERE %4$sEXISTS (SELECT * FROM constraintStatus(type='%5$s', name='%1$s')%6$s as %7$s%8$s)
                """.formatted(constraint.getName(), target ? TARGET : ACTIVATION, alias, negation,
                target ? ACTIVATION : TARGET, window, target ? "a" : "b", correlationFilter);
    }

    private void deployDeadline(Constraint constraint) {
        deployDeadline(constraint, ACTIVATION, PERMANENT_VIOLATION);
    }

    private void deployDeadline(Constraint constraint, StatementType openType, StatementType type) {
        deployDeadline(constraint, openType, type, "every ", targetCorrelation(constraint));
    }

    private void deployFirstDeadline(Constraint constraint, StatementType type) {
        deployDeadline(constraint, ACTIVATION, type, "", "");
    }

    private void deployDeadline(Constraint constraint, StatementType openType, StatementType type, String every, String correlation) {
        if (constraint.getWithinPeriod() == null) {
            return;
        }
        String name = constraint.getName();
        String query = """
                INSERT INTO constraintStatus
                SELECT '%1$s' as name, '%5$s' as type, a.timestamp as timestamp
                FROM PATTERN [
                    %6$sa=constraintStatus(type='%4$s', name='%1$s')
                        -> (timer:interval(%2$d sec) and not b=constraintStatus(type='TARGET', name='%1$s'%3$s))
                ]
                """.formatted(name, constraint.getWithinPeriod(), correlation, openType, type, every);

        deploy(constraint, query, type);
    }

    /**
     * Filter part for an activation that has to correlate with the target under the given tag.
     */
    private String activationCorrelation(Constraint constraint, String targetTag) {
        CorrelationCondition correlation = constraint.getCorrelationCondition();
        return EplQueryHelper.isCorrelationValid(correlation)
                ? ", " + EplQueryHelper.toEplCorrelation(correlation, "", targetTag + ".") : "";
    }

    private String negateCondition(ConstraintCondition condition) {
        return EplQueryHelper.toEplCondition(new ConstraintCondition(condition.param(),
                condition.operator().negate(), condition.value(), condition.timer()));
    }

    /**
     * EPL expression that holds when the GenericEvent bound to the alias is the given event and meets its condition.
     */
    private String eventMatch(String alias, Event event, ConstraintCondition condition) {
        String match = "%s.eventType = '%s'".formatted(alias, event.name());
        return condition == null ? match : match + " AND " + EplQueryHelper.toEplCondition(condition, alias + ".");
    }

    /**
     * Deploys the query as statement "constraint_type", numbered when the constraint already has one of that type.
     */
    private EPStatement deploy(Constraint constraint, String query, StatementType type) {
        long sameType = constraint.getEplStatements().stream().filter(s -> s.type() == type).count();
        String statementName = constraint.getName() + "_" + type.name().toLowerCase() + (sameType == 0 ? "" : "_" + (sameType + 1));
        ConstraintStatus status = switch (type) {
            case FULFILLMENT -> ConstraintStatus.FULFILLED;
            case TEMPORARY_VIOLATION -> ConstraintStatus.TEMPORARY_VIOLATION;
            case PERMANENT_VIOLATION -> ConstraintStatus.PERMANENT_VIOLATION;
            default -> null;
        };
        EPStatement statement = status == null
                ? esperService.deployStatements(statementName, query)
                : esperService.deployStatements(statementName, query,
                        new GenericStatusUpdateListener(constraint, status, esperService, type));
        constraint.getEplStatements().add(new EplStatement(statement.getDeploymentId(), query, type));
        return statement;
    }
}

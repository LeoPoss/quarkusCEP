package de.ur.service.constraint;

import com.espertech.esper.runtime.client.EPStatement;
import de.ur.model.Constraint;
import de.ur.model.ConstraintCondition;
import de.ur.model.ConstraintStatus;
import de.ur.model.CorrelationCondition;
import de.ur.model.EplStatement;
import de.ur.model.Event;
import de.ur.model.StatementType;
import de.ur.service.EsperService;
import de.ur.service.EplQueryHelper;
import de.ur.service.GenericStatusUpdateListener;
import lombok.extern.slf4j.Slf4j;

import java.util.ArrayList;
import java.util.List;
import java.util.StringJoiner;

@Slf4j
public abstract class BaseConstraintHandler implements ConstraintHandler {
    private final EsperService esperService;

    protected BaseConstraintHandler(EsperService esperService) {
        this.esperService = esperService;
    }

    @Override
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

            if (type == StatementType.ACTIVATION && EplQueryHelper.isCorrelationValid(correlation)) {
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

            if (type == StatementType.ACTIVATION && EplQueryHelper.isCorrelationValid(correlation)) {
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

    /**
     * Filter part for a target that has to correlate with the activation tagged "a"; empty without correlation.
     * As part of the filter, a target that does not correlate is skipped instead of ending the match.
     */
    protected String targetCorrelation(Constraint constraint) {
        CorrelationCondition correlation = constraint.getCorrelationCondition();
        return EplQueryHelper.isCorrelationValid(correlation)
                ? ", " + EplQueryHelper.toEplCorrelation(correlation, "a.", "") : "";
    }

    protected static boolean activationOpen(Constraint constraint) {
        return constraint.getStatus() == ConstraintStatus.TEMPORARY_VIOLATION
                && !EplQueryHelper.isCorrelationValid(constraint.getCorrelationCondition());
    }

    protected String statusQuery(Constraint constraint, String type) {
        return """
                SELECT id, name, type, timestamp
                FROM constraintStatus
                WHERE name = '%s' AND type = '%s'
                """.formatted(constraint.getName(), type);
    }

    protected String answeredQuery(Constraint constraint, boolean timeCondition) {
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

    protected static boolean looksBack(Constraint constraint) {
        return constraint.getWithinPeriod() != null || constraint.getCorrelationCondition() != null;
    }

    protected String lookBackQuery(Constraint constraint, String negation) {
        return "SELECT b.id, b.name, b.type, b.timestamp as timestamp " + fromLookBack(constraint, "b", negation);
    }

    protected String fromLookBack(Constraint constraint, String alias, String negation) {
        CorrelationCondition correlation = constraint.getCorrelationCondition();
        String window = constraint.getWithinPeriod() != null
                ? "#time(%d sec)".formatted(constraint.getWithinPeriod()) : "#keepall";
        String correlationFilter = EplQueryHelper.isCorrelationValid(correlation)
                ? " WHERE " + EplQueryHelper.toEplCorrelation(correlation) : "";
        boolean target = alias.equals("b");
        return """
                FROM constraintStatus(type='%2$s', name='%1$s') as %3$s
                WHERE %4$sEXISTS (SELECT * FROM constraintStatus(type='%5$s', name='%1$s')%6$s as %7$s%8$s)
                """.formatted(constraint.getName(), target ? "TARGET" : "ACTIVATION", alias, negation,
                target ? "ACTIVATION" : "TARGET", window, target ? "a" : "b", correlationFilter);
    }

    protected void deployDeadline(Constraint constraint) {
        deployDeadline(constraint, "ACTIVATION");
    }

    protected void deployDeadline(Constraint constraint, String openType) {
        if (constraint.getWithinPeriod() == null) {
            return;
        }
        String name = constraint.getName();
        String query = """
                INSERT INTO constraintStatus
                SELECT '%1$s' as name, 'PERMANENT_VIOLATION' as type, a.timestamp as timestamp
                FROM PATTERN [
                    every a=constraintStatus(type='%4$s', name='%1$s')
                        -> (timer:interval(%2$d sec) and not b=constraintStatus(type='TARGET', name='%1$s'%3$s))
                ]
                """.formatted(name, constraint.getWithinPeriod(), targetCorrelation(constraint), openType);

        deploy(constraint, query, StatementType.PERMANENT_VIOLATION);
    }

    /**
     * Filter part for an activation that has to correlate with the target under the given tag.
     */
    protected String activationCorrelation(Constraint constraint, String targetTag) {
        CorrelationCondition correlation = constraint.getCorrelationCondition();
        return EplQueryHelper.isCorrelationValid(correlation)
                ? ", " + EplQueryHelper.toEplCorrelation(correlation, "", targetTag + ".") : "";
    }

    private String negateCondition(ConstraintCondition condition) {
        return EplQueryHelper.toEplCondition(new ConstraintCondition(condition.param(),
                EplQueryHelper.negateOperator(condition.operator()), condition.value(), condition.timer()));
    }

    /**
     * EPL expression that holds when the GenericEvent bound to the alias is the given event and meets its condition.
     */
    protected String eventMatch(String alias, Event event, ConstraintCondition condition) {
        String match = "%s.eventType = '%s'".formatted(alias, event.name());
        return condition == null ? match : match + " AND " + EplQueryHelper.toEplCondition(condition, alias + ".");
    }

    /**
     * Deploys the query as statement "constraint_type", numbered when the constraint already has one of that type.
     */
    protected EPStatement deploy(Constraint constraint, String query, StatementType type) {
        long sameType = constraint.getEplStatements().stream().filter(s -> s.type() == type).count();
        String statementName = constraint.getName() + "_" + type.name().toLowerCase() + (sameType == 0 ? "" : "_" + (sameType + 1));
        EPStatement statement = esperService.deployStatements(statementName, query);
        constraint.getEplStatements().add(new EplStatement(statement.getDeploymentId(), query, type));
        ConstraintStatus status = switch (type) {
            case FULFILLMENT -> ConstraintStatus.FULFILLED;
            case TEMPORARY_VIOLATION -> ConstraintStatus.TEMPORARY_VIOLATION;
            case PERMANENT_VIOLATION -> ConstraintStatus.PERMANENT_VIOLATION;
            default -> null;
        };
        if (status != null) {
            statement.addListener(new GenericStatusUpdateListener(constraint, status, esperService, type));
        }
        return statement;
    }
}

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
import jakarta.inject.Inject;
import lombok.extern.slf4j.Slf4j;

import java.util.ArrayList;
import java.util.List;
import java.util.StringJoiner;
import java.util.regex.Pattern;

@Slf4j
public abstract class BaseConstraintHandler implements ConstraintHandler {
    private static final Pattern WHERE_CLAUSE = Pattern.compile("(?im)^\\s*WHERE\\b");

    @Inject
    protected EsperService esperService;

    @Override
    public void createDetectionQuery(StatementType type, Constraint constraint, Event event, ConstraintCondition condition) {
        String name = constraint.getName();
        CorrelationCondition correlation = constraint.getCorrelationCondition();
        if (condition.timer() == null) {

            // --- 1. Build the SELECT clause ---
            StringJoiner selectClause = new StringJoiner(", ");
            selectClause.add("id");
            selectClause.add("'" + name + "' as name");
            selectClause.add("'" + type + "' as type");
            selectClause.add("timestamp as timestamp");
            selectClause.add("payload as payload");

            String query = "INSERT INTO constraintStatus SELECT " + selectClause + " FROM GenericEvent";

            // --- 2. Build the WHERE clause from a list of all conditions ---
            List<String> conditions = new ArrayList<>();

            // Condition A: The base event type
            conditions.add("eventType = '" + event.name() + "'");

            // Condition B: The simple activation/target condition
            if (EplQueryHelper.isConditionValid(condition)) {
                conditions.add(EplQueryHelper.toEplCondition(condition));
            }

            // Condition C: The correlation existence check (for activations only)
            if (type == StatementType.ACTIVATION && EplQueryHelper.isCorrelationValid(correlation)) {
                String existenceCheck = "payload('" + correlation.activationParam() + "') IS NOT NULL";
                conditions.add(existenceCheck);
            }

            // --- 3. Assemble the final query ---
            query += " WHERE " + String.join(" AND ", conditions);

            deploy(constraint, query, type);
        } else {

            // --- Timer-based detection query using pattern matching ---

            // --- 1. Build the SELECT clause with t1 prefix ---
            StringJoiner selectClause = new StringJoiner(", ");
            selectClause.add("t1.id AS id");
            selectClause.add("'" + name + "' AS name");
            selectClause.add("'" + type + "' AS type");
            selectClause.add("t1.timestamp AS timestamp");
            selectClause.add("t1.payload AS payload");

            String query = "INSERT INTO constraintStatus SELECT " + selectClause + " FROM pattern [";

            // --- 2. Build the pattern conditions ---
            List<String> patternConditions = new ArrayList<>();

            // Condition A: The base event type
            patternConditions.add("eventType = '" + event.name() + "'");

            // Condition B: The simple activation/target condition
            if (EplQueryHelper.isConditionValid(condition)) {
                patternConditions.add(EplQueryHelper.toEplCondition(condition));
            }

            // Condition C: The correlation existence check (for activations only)
            if (type == StatementType.ACTIVATION && EplQueryHelper.isCorrelationValid(correlation)) {
                String existenceCheck = "payload('" + correlation.activationParam() + "') IS NOT NULL";
                patternConditions.add(existenceCheck);
            }

            // --- 3. Build the pattern clause with timer guard ---
            query += "every t1 = GenericEvent(" + String.join(", ", patternConditions) + ")";
            
            if (EplQueryHelper.isConditionValid(condition)) {
                String negatedCondition = negateCondition(condition);
                query += " -> (timer:interval(" + condition.timer() + " sec) ";
                query += "and not GenericEvent(eventType = '" + event.name() + "', " + negatedCondition + "))";
            } else {
                query += " -> timer:interval(" + condition.timer() + " sec)";
            }
            
            query += "]";

            deploy(constraint, query, type);
        }

    }

    String appendCondition(String baseQuery, String conditionPart) {
        // Do nothing if the new condition is null or empty
        if (conditionPart == null || conditionPart.isBlank()) {
            return baseQuery;
        }

        // A WHERE clause starts its own line; a constraint name containing "where" sits inside a line
        if (WHERE_CLAUSE.matcher(baseQuery).find()) {
            return baseQuery + " AND " + conditionPart;
        } else {
            return baseQuery + " WHERE " + conditionPart;
        }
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
        return statement;
    }

    /**
     * Deploys the query; each match sets the constraint status that belongs to the statement type.
     */
    protected void deploy(Constraint constraint, String query, StatementType type, boolean removeOnUpdate) {
        ConstraintStatus status = switch (type) {
            case FULFILLMENT -> ConstraintStatus.FULFILLED;
            case TEMPORARY_VIOLATION -> ConstraintStatus.TEMPORARY_VIOLATION;
            case PERMANENT_VIOLATION -> ConstraintStatus.PERMANENT_VIOLATION;
            default -> throw new IllegalArgumentException("No status for statement type: " + type);
        };
        deploy(constraint, query, type)
                .addListener(new GenericStatusUpdateListener(constraint, status, removeOnUpdate, esperService, type));
    }
}

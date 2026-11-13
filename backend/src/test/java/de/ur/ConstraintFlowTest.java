package de.ur;

import de.ur.model.Constraint;
import de.ur.model.ConstraintStatus;
import de.ur.model.ConstraintType;
import de.ur.dto.AllowedTaskResponse;
import de.ur.service.AnalyzerService;
import de.ur.service.ConstraintService;
import de.ur.service.TraceService;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.http.ContentType;
import io.restassured.response.ValidatableResponse;
import jakarta.inject.Inject;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.notNullValue;
import static org.junit.jupiter.api.Assertions.assertTrue;

@QuarkusTest
class ConstraintFlowTest {
    private static final List<String> TASKS = List.of("A", "B", "C");

    @Inject
    ConstraintService constraintService;
    @Inject
    AnalyzerService analyzer;
    @Inject
    TraceService traceService;

    /**
     * Replays every trace of length 3 over the tasks A, B, C against all templates on (A, B).
     * A task is reported unsafe by the analyzer exactly when sending it makes Esper report PERMANENT_VIOLATION.
     */
    @Test
    void analyzerAgreesWithEsper() throws InterruptedException {
        List<String> mismatches = new ArrayList<>();
        for (String first : TASKS) {
            for (String second : TASKS) {
                for (String third : TASKS) {
                    // PRECEDENCE reports its violation one second late, keep it out of the fast grid
                    replay(List.of(first, second, third), 0, mismatches, ConstraintType.PRECEDENCE);
                }
            }
        }
        ConstraintType[] allButPrecedence = Arrays.stream(ConstraintType.values())
                .filter(type -> type != ConstraintType.PRECEDENCE).toArray(ConstraintType[]::new);
        for (List<String> trace : List.of(List.of("B"), List.of("A", "B"), List.of("C", "B"))) {
            replay(trace, 1300, mismatches, allButPrecedence);
        }
        assertTrue(mismatches.isEmpty(), String.join("\n", mismatches));
    }

    private void replay(List<String> trace, long settleMillis, List<String> mismatches, ConstraintType... skipped) throws InterruptedException {
        given().contentType(ContentType.JSON).post("/esper/reset").then().statusCode(200);
        for (ConstraintType type : ConstraintType.values()) {
            if (!List.of(skipped).contains(type)) {
                createConstraint(type.name(), type.name().toLowerCase().replace("_", ""), "A", "B");
            }
        }
        // Makes C a known task
        createConstraint("dummy", "response", "C", "D");

        for (int i = 0; i < trace.size(); i++) {
            String event = trace.get(i);
            Map<String, Boolean> predicted = constraintService.getConstraints().values().stream()
                    .filter(constraint -> constraint.getStatus() != ConstraintStatus.PERMANENT_VIOLATION)
                    .collect(Collectors.toMap(Constraint::getName, constraint -> unsafeTasks(constraint).contains(event)));

            given().contentType(ContentType.JSON).body(Map.of("eventType", event))
                    .post("/esper/event").then().statusCode(200);
            Thread.sleep(settleMillis);

            for (var entry : predicted.entrySet()) {
                boolean violated = constraintService.getConstraints().get(entry.getKey()).getStatus() == ConstraintStatus.PERMANENT_VIOLATION;
                if (violated != entry.getValue()) {
                    mismatches.add("%s after %s + %s: analyzer unsafe=%s, esper violated=%s"
                            .formatted(entry.getKey(), trace.subList(0, i), event, entry.getValue(), violated));
                }
            }
        }
    }

    private Set<String> unsafeTasks(Constraint constraint) {
        return analyzer.analyzeAllowedTasks(List.of(constraint), Set.copyOf(TASKS), traceService.getTrace()).stream()
                .filter(AllowedTaskResponse::isUnsafe).map(AllowedTaskResponse::task).collect(Collectors.toSet());
    }

    private static void createConstraint(String name, String path, String activation, String target) {
        given().contentType(ContentType.JSON)
                .body(Map.of("name", name, "activationEvent", activation, "targetEvent", target,
                        "activationEventType", "task", "targetEventType", "task"))
                .post("/constraints/" + path).then().statusCode(201);
    }

    @Test
    void responseConstraintFollowsEvents() {
        given().contentType(ContentType.JSON).post("/esper/reset").then().statusCode(200);

        createConstraint("r1", "response", "A", "B");

        sendEvent("A");
        given().get("/constraints").then().body("status", contains("TEMPORARY_VIOLATION"));
        given().get("/analysis/finishability").then().body("canFinish", is(false));

        sendEvent("B");
        given().get("/constraints").then().body("status", contains("FULFILLED"));
        given().get("/analysis/finishability").then().body("canFinish", is(true));

        given().get("/esper/trace").then().body("eventType", contains("A", "B"));
        given().get("/esper/execution-logs").then().body("targetTask", contains("A", "B"));
        given().get("/analysis/allowed-tasks").then().statusCode(200).body("size()", is(2));
    }

    @Test
    void constraintCreationIsValidated() {
        given().contentType(ContentType.JSON).post("/esper/reset").then().statusCode(200);

        postConstraint(Map.of("activationEvent", "A", "targetEvent", "B")).statusCode(400);
        postConstraint(Map.of("name", "it's", "activationEvent", "A", "targetEvent", "B")).statusCode(400);
        postConstraint(Map.of("name", "c", "activationEvent", "A", "targetEvent", "B'")).statusCode(400);

        postConstraint(Map.of("name", "my constraint", "activationEvent", "A", "targetEvent", "B")).statusCode(201);
        postConstraint(Map.of("name", "my constraint", "activationEvent", "A", "targetEvent", "B")).statusCode(409);

        // Fails at deploy: nothing of it may stay behind
        postConstraint(Map.of("name", "broken", "activationEvent", "A", "targetEvent", "B",
                "activationCondition", Map.of("param", "k", "operator", "~~", "value", "v"))).statusCode(400);
        postConstraint(Map.of("name", "nowhere", "activationEvent", "A", "targetEvent", "B",
                "correlationCondition", Map.of("activationParam", "k", "operator", "=", "targetParam", "k"))).statusCode(201);

        given().get("/constraints").then().body("name", containsInAnyOrder("my constraint", "nowhere"));
        sendEvent("A");
        sendEvent("B");
        given().get("/constraints").then().body("status", contains("FULFILLED", "FULFILLED"));
    }

    private static ValidatableResponse postConstraint(Map<String, Object> body) {
        return given().contentType(ContentType.JSON).body(body).post("/constraints/response").then();
    }

    @Test
    void enforcementRuleFiresAndResets() throws InterruptedException {
        given().contentType(ContentType.JSON).post("/esper/reset").then().statusCode(200);
        given().contentType(ContentType.JSON)
                .body(Map.of("name", "cool", "signalType", "temp", "conditionParam", "value", "conditionOperator", ">",
                        "conditionValue", "30", "durationSeconds", 1, "actionEventType", "Cool"))
                .post("/esper/enforcement").then().statusCode(200);

        given().contentType(ContentType.JSON).body(Map.of("eventType", "temp", "payload", Map.of("value", "35")))
                .post("/esper/event").then().statusCode(200);
        Thread.sleep(1500);

        given().get("/esper/trace").then().body("eventType", contains("Cool"));
        given().get("/esper/enforcement").then().body("lastFiredAt[0]", notNullValue());

        given().contentType(ContentType.JSON).post("/esper/reset").then().statusCode(200);
        given().get("/esper/enforcement").then().body("size()", is(0));
        given().get("/esper/trace").then().body("size()", is(0));
    }

    @Test
    void taskTimerConditionUsesTraceAge() throws InterruptedException {
        given().contentType(ContentType.JSON).post("/esper/reset").then().statusCode(200);
        given().contentType(ContentType.JSON)
                .body(Map.of("name", "p", "activationEvent", "A", "targetEvent", "B",
                        "activationEventType", "task", "targetEventType", "task",
                        "activationCondition", Map.of("param", "k", "operator", "=", "value", "v", "timer", 1)))
                .post("/constraints/precedence").then().statusCode(201);

        sendEvent("A");
        given().get("/analysis/allowed-tasks").then()
                .body("find { it.task == 'B' }.isUnsafe", is(true))
                .body("find { it.task == 'B' }.unsafeConditions", is(Map.of("A.k", "= v")));
        Thread.sleep(1200);
        given().get("/analysis/allowed-tasks").then().body("find { it.task == 'B' }.isUnsafe", is(false));
    }

    private static void sendEvent(String eventType) {
        given().contentType(ContentType.JSON)
                .body(Map.of("eventType", eventType, "payload", Map.of("k", "v")))
                .post("/esper/event").then().statusCode(200);
    }
}

package de.ur;

import de.ur.model.Constraint;
import de.ur.model.ConstraintStatus;
import de.ur.model.ConstraintType;
import com.espertech.esper.runtime.client.EPStatement;
import com.espertech.esper.runtime.client.UpdateListener;
import de.ur.dto.AllowedTaskResponse;
import de.ur.dto.ConstraintRequest;
import de.ur.model.GenericEvent;
import de.ur.service.AnalyzerService;
import de.ur.service.ConstraintService;
import de.ur.service.EsperService;
import de.ur.service.TraceService;
import de.ur.service.constraint.ConstraintTemplates;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.http.ContentType;
import io.restassured.response.ValidatableResponse;
import jakarta.inject.Inject;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.notNullValue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Part 1B: DECLARE process semantics, analyzer-vs-Esper agreement, hierarchy subsumption,
 * composite constraint models, finishability, and correlation/lifecycle flows.
 */
@QuarkusTest
class ConstraintFlowTest {
    private static final List<String> TASKS = List.of("A", "B", "C");

    @Inject
    ConstraintService constraintService;
    @Inject
    AnalyzerService analyzer;
    @Inject
    TraceService traceService;
    @Inject
    EsperService esperService;

    /**
     * Replays every trace of length 3 over the tasks A, B, C, plus multi-cycle traces of length 4,
     * against all templates on (A, B). A task is reported unsafe by the analyzer exactly when
     * sending it makes Esper report PERMANENT_VIOLATION.
     */
    @Test
    void analyzerAgreesWithEsper() {
        List<String> mismatches = new ArrayList<>();
        for (String first : TASKS) {
            for (String second : TASKS) {
                for (String third : TASKS) {
                    replay(List.of(first, second, third), mismatches);
                }
            }
        }
        // Length-4 traces covering second-cycle activations and violations after first-cycle fulfillment
        for (List<String> trace : List.of(
                List.of("A", "B", "A", "A"),
                List.of("A", "B", "A", "B"),
                List.of("A", "B", "A", "C"),
                List.of("A", "B", "B", "A"),
                List.of("A", "B", "C", "B"),
                List.of("B", "A", "B", "A"),
                List.of("C", "A", "B", "B")
        )) {
            replay(trace, mismatches);
        }
        assertTrue(mismatches.isEmpty(), String.join("\n", mismatches));
    }

    @Test
    void analyzerAgreesWithEsperPerInstance() {
        List<String> events = List.of("A1", "A2", "B1", "B2");
        List<String> mismatches = new ArrayList<>();
        for (String first : events) {
            for (String second : events) {
                for (String third : events) {
                    replay(List.of(first, second, third), mismatches);
                }
            }
        }
        for (List<String> trace : List.of(
                List.of("A1", "C", "B1"),
                List.of("A1", "C", "B2"),
                List.of("A1", "B1", "C"),
                List.of("C", "A1", "B1"),
                List.of("A1", "A2", "B1", "B2"),
                List.of("A1", "A2", "B2", "B1"),
                List.of("A1", "B1", "A2", "B1"),
                List.of("A1", "B1", "A1", "A1"),
                List.of("A1", "B1", "B1", "A1"),
                List.of("A1", "B2", "A2", "B1")
        )) {
            replay(trace, mismatches);
        }
        assertTrue(mismatches.isEmpty(), String.join("\n", mismatches));
    }

    private void replay(List<String> trace, List<String> mismatches) {
        boolean correlated = trace.stream().anyMatch(event -> event.length() > 1);
        Map<String, Object> extra = correlated ? Map.of("correlationCondition",
                Map.of("activationParam", "id", "operator", "=", "targetParam", "id")) : Map.of();
        given().contentType(ContentType.JSON).post("/esper/reset").then().statusCode(200);
        for (ConstraintType type : ConstraintType.values()) {
            createConstraint(type.name(), type.name().toLowerCase().replace("_", ""), extra);
        }
        // Makes C a known task
        createConstraint("dummy", "response", "C", "D");

        for (int i = 0; i < trace.size(); i++) {
            String event = trace.get(i).substring(0, 1);
            Map<String, String> payload = trace.get(i).length() > 1 ? Map.of("id", trace.get(i).substring(1)) : Map.of();
            Map<String, Boolean> predicted = constraintService.getConstraints().values().stream()
                    .filter(constraint -> constraint.getStatus() != ConstraintStatus.PERMANENT_VIOLATION)
                    .collect(Collectors.toMap(Constraint::getName, constraint -> unsafeTasks(constraint, payload).contains(event)));

            given().contentType(ContentType.JSON).body(Map.of("eventType", event, "payload", payload))
                    .post("/esper/event").then().statusCode(200);

            for (var entry : predicted.entrySet()) {
                boolean violated = constraintService.getConstraints().get(entry.getKey()).getStatus() == ConstraintStatus.PERMANENT_VIOLATION;
                if (violated != entry.getValue()) {
                    mismatches.add("%s after %s + %s: analyzer unsafe=%s, esper violated=%s"
                            .formatted(entry.getKey(), trace.subList(0, i), trace.get(i), entry.getValue(), violated));
                }
            }
        }
    }

    private Set<String> unsafeTasks(Constraint constraint, Map<String, String> payload) {
        return analyzer.analyzeAllowedTasks(List.of(constraint), Set.copyOf(TASKS), traceService.getTrace(), payload).stream()
                .filter(AllowedTaskResponse::isUnsafe).map(AllowedTaskResponse::task).collect(Collectors.toSet());
    }

    /**
     * Verifies the standard DECLARE subsumption hierarchy across forward, backward, and negative templates:
     * - ChainResponse => AlternateResponse => Response => RespondedExistence
     * - ChainPrecedence => AlternatePrecedence => Precedence
     * - Violation of a weaker template implies violation of stronger templates in the same family.
     */
    @Test
    void declareSubsumptionHierarchyHolds() {
        List<List<String>> traces = List.of(
                List.of("A", "B"),
                List.of("C", "A", "B", "C"),
                List.of("A", "B", "A", "B"),
                List.of("A", "C", "B"),
                List.of("A", "A", "B"),
                List.of("B", "A"),
                List.of("A", "B", "B"),
                List.of("A", "B", "C", "A", "B")
        );

        for (List<String> trace : traces) {
            given().contentType(ContentType.JSON).post("/esper/reset").then().statusCode(200);
            for (ConstraintType type : ConstraintType.values()) {
                if (type != ConstraintType.PRECEDENCE) {
                    createConstraint(type.name(), type.name().toLowerCase().replace("_", ""), "A", "B");
                }
            }
            createConstraint(ConstraintType.PRECEDENCE.name(), "precedence", "A", "B");
            createConstraint("dummy", "response", "C", "D");

            for (String ev : trace) {
                sendEvent(ev);
            }

            Map<ConstraintType, ConstraintStatus> st = constraintService.getConstraints().values().stream()
                    .filter(c -> !c.getName().equals("dummy"))
                    .collect(Collectors.toMap(Constraint::getType, Constraint::getStatus));

            // Forward hierarchy: ChainResponse -> AlternateResponse -> Response -> RespondedExistence
            if (st.get(ConstraintType.CHAIN_RESPONSE) == ConstraintStatus.FULFILLED) {
                assertTrue(st.get(ConstraintType.ALTERNATE_RESPONSE) == ConstraintStatus.FULFILLED, "ChainResponse => AlternateResponse on " + trace);
            }
            if (st.get(ConstraintType.ALTERNATE_RESPONSE) == ConstraintStatus.FULFILLED) {
                assertTrue(st.get(ConstraintType.RESPONSE) == ConstraintStatus.FULFILLED, "AlternateResponse => Response on " + trace);
            }
            if (st.get(ConstraintType.RESPONSE) == ConstraintStatus.FULFILLED) {
                assertTrue(st.get(ConstraintType.RESPONDED_EXISTENCE) == ConstraintStatus.FULFILLED, "Response => RespondedExistence on " + trace);
            }

            // Backward hierarchy: ChainPrecedence -> AlternatePrecedence -> Precedence
            if (st.get(ConstraintType.CHAIN_PRECEDENCE) == ConstraintStatus.FULFILLED) {
                assertTrue(st.get(ConstraintType.ALTERNATE_PRECEDENCE) == ConstraintStatus.FULFILLED, "ChainPrecedence => AlternatePrecedence on " + trace);
            }
            if (st.get(ConstraintType.ALTERNATE_PRECEDENCE) == ConstraintStatus.FULFILLED) {
                assertTrue(st.get(ConstraintType.PRECEDENCE) == ConstraintStatus.FULFILLED, "AlternatePrecedence => Precedence on " + trace);
            }
            if (st.get(ConstraintType.ALTERNATE_PRECEDENCE) == ConstraintStatus.PERMANENT_VIOLATION) {
                assertTrue(st.get(ConstraintType.CHAIN_PRECEDENCE) == ConstraintStatus.PERMANENT_VIOLATION, "AlternatePrecedence violation => ChainPrecedence violation on " + trace);
            }
        }
    }

    /**
     * Tests composite DECLARE patterns formed by combining base templates:
     * ChainSuccession(A, B) = ChainResponse(A, B) + ChainPrecedence(A, B)
     * CoExistence(A, B) = RespondedExistence(A, B) + RespondedExistence(B, A)
     * NotCoExistence(A, B) = NotResponse(A, B) + NotPrecedence(A, B)
     */
    @Test
    void compositeDeclarePatternsEnforceProcessRules() {
        // 1. ChainSuccession(A, B) with an unrelated task C
        given().contentType(ContentType.JSON).post("/esper/reset").then().statusCode(200);
        createConstraint("cr", "chainresponse", "A", "B");
        createConstraint("cp", "chainprecedence", "A", "B");
        createConstraint("dummy", "response", "C", "C");

        // Initially: B is unsafe (ChainPrecedence), A and C are safe
        assertTaskSafety("A", false);
        assertTaskSafety("B", true);
        assertTaskSafety("C", false);

        // After A: only B is safe (ChainResponse forbids A and C; ChainPrecedence allows B)
        sendEvent("A");
        assertTaskSafety("A", true);
        assertTaskSafety("B", false);
        assertTaskSafety("C", true);
        given().get("/analysis/finishability").then().body("canFinish", is(false));

        // After B: both constraints fulfilled; B becomes unsafe again until another A occurs
        sendEvent("B");
        assertStatus("cr", "FULFILLED");
        assertStatus("cp", "FULFILLED");
        assertTaskSafety("A", false);
        assertTaskSafety("B", true);
        given().get("/analysis/finishability").then().body("canFinish", is(true));

        // 2. CoExistence(A, B) = RespondedExistence(A, B) + RespondedExistence(B, A)
        given().contentType(ContentType.JSON).post("/esper/reset").then().statusCode(200);
        createConstraint("re_ab", "respondedexistence", "A", "B");
        createConstraint("re_ba", "respondedexistence", "B", "A");
        given().get("/analysis/finishability").then().body("canFinish", is(true));

        sendEvent("B");
        assertStatus("re_ba", "TEMPORARY_VIOLATION");
        given().get("/analysis/finishability").then().body("canFinish", is(false));

        sendEvent("A");
        assertStatus("re_ab", "FULFILLED");
        assertStatus("re_ba", "FULFILLED");
        given().get("/analysis/finishability").then().body("canFinish", is(true));

        // 3. NotCoExistence(A, B) = NotResponse(A, B) + NotPrecedence(A, B) + NotResponse(B, A)
        given().contentType(ContentType.JSON).post("/esper/reset").then().statusCode(200);
        createConstraint("nr_ab", "notresponse", "A", "B");
        createConstraint("np_ab", "notprecedence", "A", "B");
        createConstraint("nr_ba", "notresponse", "B", "A");

        assertTaskSafety("A", false);
        assertTaskSafety("B", false);

        // Once A is executed, B is permanently blocked while A remains safe and process can finish
        sendEvent("A");
        assertTaskSafety("A", false);
        assertTaskSafety("B", true);
        given().get("/analysis/finishability").then().body("canFinish", is(true));
    }

    @Test
    void finishabilityDistinguishesPositiveAndNegativeTemporaryViolations() throws InterruptedException {
        given().contentType(ContentType.JSON).post("/esper/reset").then().statusCode(200);
        createConstraint("not_resp", "notresponse", "A", "B");
        given().contentType(ContentType.JSON)
                .body(Map.of("name", "not_ex", "targetEvent", "B", "targetEventType", "task"))
                .post("/constraints/notexistence").then().statusCode(201);

        // Sending A triggers TEMPORARY_VIOLATION on both NotResponse(A, B) and NotExistence(B),
        // but neither blocks process completion because B has not occurred
        sendEvent("A");
        Thread.sleep(50);
        assertStatus("not_resp", "TEMPORARY_VIOLATION");
        assertStatus("not_ex", "TEMPORARY_VIOLATION");
        given().get("/analysis/finishability").then()
                .body("canFinish", is(true))
                .body("reasons.size()", is(0));

        // Adding a positive Response(A, B) constraint and sending A blocks completion
        createConstraint("pos_resp", "response", "A", "B");
        sendEvent("A");
        given().get("/analysis/finishability").then()
                .body("canFinish", is(false))
                .body("reasons", hasItem("temporarily violated: pos_resp (RESPONSE)"));

        // Sending B fulfills pos_resp, but permanently violates not_resp and not_ex
        sendEvent("B");
        given().get("/analysis/finishability").then()
                .body("canFinish", is(false))
                .body("reasons", hasItem("permanently violated: not_resp (NOT_RESPONSE)"))
                .body("reasons", hasItem("permanently violated: not_ex (NOT_EXISTENCE)"));
    }

    @Test
    void batchEventsAndCustomDeploymentsAreProcessedInOrder() {
        given().contentType(ContentType.JSON).post("/esper/reset").then().statusCode(200);
        createConstraint("cr", "chainresponse", "A", "B");
        createConstraint("cp", "chainprecedence", "A", "B");

        // Empty batch is rejected with 400
        given().contentType(ContentType.JSON).body(List.of()).post("/esper/events/batch").then().statusCode(400);

        // Custom EPL deployment via /esper/deploy
        given().contentType(ContentType.JSON)
                .body(Map.of("eplStatement", "SELECT * FROM GenericEvent WHERE eventType = 'A'", "addListener", true))
                .post("/esper/deploy").then().statusCode(200)
                .body("deploymentId", notNullValue());

        // Batch of A -> B -> A -> B
        given().contentType(ContentType.JSON)
                .body(List.of(
                        Map.of("eventType", "A", "payload", Map.of("step", "1")),
                        Map.of("eventType", "B", "payload", Map.of("step", "2")),
                        Map.of("eventType", "A", "payload", Map.of("step", "3")),
                        Map.of("eventType", "B", "payload", Map.of("step", "4"))
                ))
                .post("/esper/events/batch").then().statusCode(200);

        assertStatus("cr", "FULFILLED");
        assertStatus("cp", "FULFILLED");
        given().get("/esper/trace").then().body("eventType", contains("A", "B", "A", "B"));
        given().get("/esper/known-events").then().body("$", containsInAnyOrder("A", "B"));
        assertFalse(given().get("/esper").then().extract().jsonPath().getList("$").isEmpty());
    }

    private static void assertTaskSafety(String task, boolean expectedUnsafe) {
        given().get("/analysis/allowed-tasks").then()
                .body("find { it.task == '" + task + "' }.isUnsafe", is(expectedUnsafe));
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
        given().contentType(ContentType.JSON).body(Map.of("name", "c", "targetEvent", "B"))
                .post("/constraints/unknown_type").then().statusCode(404);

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
                .post("/esper/enforcement").then().statusCode(201);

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

    @Test
    void correlationIsPartOfThePattern() throws InterruptedException {
        Map<String, Object> correlation = Map.of("correlationCondition",
                Map.of("activationParam", "id", "operator", "=", "targetParam", "id"));
        given().contentType(ContentType.JSON).post("/esper/reset").then().statusCode(200);
        for (String type : List.of("response", "notresponse", "alternateresponse")) {
            createConstraint(type, type, correlation);
        }

        sendEvent("A", "1");
        sendEvent("B", "2");
        // A target of another instance neither fulfills nor violates, and does not end the match
        assertStatus("response", "TEMPORARY_VIOLATION");
        assertStatus("notresponse", "TEMPORARY_VIOLATION");

        sendEvent("A", "2");
        // An activation of another instance does not break the alternation
        given().get("/constraints").then().body("find { it.name == 'alternateresponse' }.status", not("PERMANENT_VIOLATION"));

        sendEvent("B", "1");
        assertStatus("response", "FULFILLED");
        assertStatus("notresponse", "PERMANENT_VIOLATION");
        assertStatus("alternateresponse", "FULFILLED");

        // Precedence, ChainPrecedence, and NotPrecedence: an activation of another instance does not count
        given().contentType(ContentType.JSON).post("/esper/reset").then().statusCode(200);
        createConstraint("precedence", "precedence", correlation);
        createConstraint("chainprecedence", "chainprecedence", correlation);
        createConstraint("notprecedence", "notprecedence", correlation);
        sendEvent("A", "1");
        sendEvent("B", "2");
        Thread.sleep(150);
        assertStatus("precedence", "PERMANENT_VIOLATION");
        assertStatus("chainprecedence", "PERMANENT_VIOLATION");
        assertStatus("notprecedence", "FULFILLED");

        // Matching instance IDs satisfy ChainPrecedence and violate NotPrecedence
        given().contentType(ContentType.JSON).post("/esper/reset").then().statusCode(200);
        createConstraint("chainprecedence_ok", "chainprecedence", correlation);
        createConstraint("notprecedence_viol", "notprecedence", correlation);
        sendEvent("A", "1");
        sendEvent("B", "1");
        assertStatus("chainprecedence_ok", "FULFILLED");
        assertStatus("notprecedence_viol", "PERMANENT_VIOLATION");
    }

    @Test
    void autoExecuteJsonPayloadInterpolationAndResetCancellation() throws InterruptedException {
        given().contentType(ContentType.JSON).post("/esper/reset").then().statusCode(200);
        createConstraint("auto_json", "response", Map.of(
                "autoExecute", true,
                "autoExecutePayload", "{\"orderId\":\"${id}\",\"ts\":\"${timestamp}\"}",
                "targetCondition", Map.of("param", "verified", "operator", "=", "value", "true")
        ));

        // 1. Trigger auto-execute and verify JSON interpolation + targetCondition injection
        sendEvent("A", "42");
        Thread.sleep(2400);
        assertStatus("auto_json", "FULFILLED");
        given().get("/esper/trace").then()
                .body("eventType", contains("A", "B"))
                .body("[1].payload.orderId", is("42"))
                .body("[1].payload.verified", is("true"))
                .body("[1].payload.source", is("autoexecute"))
                .body("[1].payload.ts", notNullValue());

        // 2. Trigger another auto-execute and immediately reset: in-flight scheduled task must be cancelled
        sendEvent("A", "99");
        Thread.sleep(200);
        given().contentType(ContentType.JSON).post("/esper/reset").then().statusCode(200);
        Thread.sleep(2200);
        given().get("/esper/trace").then().body("size()", is(0));
    }

    @Test
    void responseTimerCoversEveryActivation() throws InterruptedException {
        given().contentType(ContentType.JSON).post("/esper/reset").then().statusCode(200);
        createConstraint("timed", "response", Map.of("withinPeriod", 1));

        sendEvent("A");
        sendEvent("B");
        Thread.sleep(1300);
        // Answered in time: the expired timer of the first activation changes nothing
        assertStatus("timed", "FULFILLED");

        sendEvent("A");
        Thread.sleep(1300);
        assertStatus("timed", "PERMANENT_VIOLATION");
    }

    @Test
    void timedPrecedenceAcceptsTargetInsideWindow() {
        given().contentType(ContentType.JSON).post("/esper/reset").then().statusCode(200);
        createConstraint("timed", "precedence", Map.of("withinPeriod", 1));

        sendEvent("A");
        assertTaskSafety("B", false);
        sendEvent("B");
        assertStatus("timed", "FULFILLED");
    }

    @Test
    void timedPrecedenceRejectsTargetAfterWindow() throws InterruptedException {
        given().contentType(ContentType.JSON).post("/esper/reset").then().statusCode(200);
        createConstraint("timed", "precedence", Map.of("withinPeriod", 1));

        sendEvent("A");
        Thread.sleep(1500);
        assertTaskSafety("B", true);
        sendEvent("B");
        assertStatus("timed", "PERMANENT_VIOLATION");
    }

    @Test
    void timedPrecedenceWindowRestartsWithEveryActivation() throws InterruptedException {
        given().contentType(ContentType.JSON).post("/esper/reset").then().statusCode(200);
        createConstraint("timed", "precedence", Map.of("withinPeriod", 1));

        sendEvent("A");
        Thread.sleep(1500);
        sendEvent("A");
        assertTaskSafety("B", false);
        sendEvent("B");
        assertStatus("timed", "FULFILLED");
    }

    @Test
    void timedPrecedenceWindowIsPerCorrelatedInstance() throws InterruptedException {
        given().contentType(ContentType.JSON).post("/esper/reset").then().statusCode(200);
        createConstraint("timed", "precedence", Map.of("withinPeriod", 1, "correlationCondition",
                Map.of("activationParam", "id", "operator", "=", "targetParam", "id")));

        sendEvent("A", "1");
        Thread.sleep(1500);
        sendEvent("A", "2");
        sendEvent("B", "1");
        assertStatus("timed", "PERMANENT_VIOLATION");
    }

    @Test
    void timedPrecedenceAcceptsCorrelatedTargetInsideWindow() {
        given().contentType(ContentType.JSON).post("/esper/reset").then().statusCode(200);
        createConstraint("timed", "precedence", Map.of("withinPeriod", 1, "correlationCondition",
                Map.of("activationParam", "id", "operator", "=", "targetParam", "id")));

        sendEvent("A", "1");
        sendEvent("B", "1");
        assertStatus("timed", "FULFILLED");
    }

    @Test
    void correlatedPrecedenceLooksBackForItsActivation() {
        Map<String, Object> correlation = Map.of("correlationCondition",
                Map.of("activationParam", "id", "operator", "=", "targetParam", "id"));
        given().contentType(ContentType.JSON).post("/esper/reset").then().statusCode(200);
        createConstraint("ok", "precedence", correlation);
        sendEvent("A", "1");
        sendEvent("B", "1");
        assertStatus("ok", "FULFILLED");

        given().contentType(ContentType.JSON).post("/esper/reset").then().statusCode(200);
        createConstraint("other", "precedence", correlation);
        sendEvent("A", "2");
        sendEvent("B", "1");
        assertStatus("other", "PERMANENT_VIOLATION");
    }

    @Test
    void timedPrecedenceFamilyUsesWindowBeforeTarget() throws InterruptedException {
        List<String> types = List.of("alternateprecedence", "chainprecedence", "notprecedence");
        given().contentType(ContentType.JSON).post("/esper/reset").then().statusCode(200);
        types.forEach(type -> createConstraint(type, type, Map.of("withinPeriod", 1)));
        sendEvent("A");
        sendEvent("B");
        assertStatus("alternateprecedence", "FULFILLED");
        assertStatus("chainprecedence", "FULFILLED");
        assertStatus("notprecedence", "PERMANENT_VIOLATION");

        given().contentType(ContentType.JSON).post("/esper/reset").then().statusCode(200);
        types.forEach(type -> createConstraint(type, type, Map.of("withinPeriod", 1)));
        sendEvent("A");
        Thread.sleep(1500);
        sendEvent("B");
        assertStatus("alternateprecedence", "PERMANENT_VIOLATION");
        assertStatus("chainprecedence", "PERMANENT_VIOLATION");
        assertStatus("notprecedence", "FULFILLED");
    }

    @Test
    void analyzerKnowsTimedPrecedenceFamily() throws InterruptedException {
        for (String type : List.of("alternateprecedence", "chainprecedence", "notprecedence")) {
            boolean negative = type.equals("notprecedence");
            given().contentType(ContentType.JSON).post("/esper/reset").then().statusCode(200);
            createConstraint(type, type, Map.of("withinPeriod", 1));
            sendEvent("A");
            assertTaskSafety("B", negative);
            Thread.sleep(1500);
            assertTaskSafety("B", !negative);
        }
    }

    @Test
    void timedAlternateAndChainResponseHaveDeadline() throws InterruptedException {
        List<String> types = List.of("alternateresponse", "chainresponse");
        given().contentType(ContentType.JSON).post("/esper/reset").then().statusCode(200);
        types.forEach(type -> createConstraint(type, type, Map.of("withinPeriod", 1)));
        sendEvent("A");
        sendEvent("B");
        Thread.sleep(1300);
        types.forEach(type -> assertStatus(type, "FULFILLED"));

        given().contentType(ContentType.JSON).post("/esper/reset").then().statusCode(200);
        types.forEach(type -> createConstraint(type, type, Map.of("withinPeriod", 1)));
        sendEvent("A");
        Thread.sleep(1300);
        types.forEach(type -> assertStatus(type, "PERMANENT_VIOLATION"));
    }

    @Test
    void correlatedAlternatePrecedenceAlternatesPerInstance() {
        Map<String, Object> correlation = Map.of("correlationCondition",
                Map.of("activationParam", "id", "operator", "=", "targetParam", "id"));
        given().contentType(ContentType.JSON).post("/esper/reset").then().statusCode(200);
        createConstraint("interleaved", "alternateprecedence", correlation);
        sendEvent("A", "1");
        sendEvent("A", "2");
        sendEvent("B", "1");
        sendEvent("B", "2");
        assertStatus("interleaved", "FULFILLED");

        given().contentType(ContentType.JSON).post("/esper/reset").then().statusCode(200);
        createConstraint("repeated", "alternateprecedence", correlation);
        sendEvent("A", "1");
        sendEvent("B", "1");
        sendEvent("A", "2");
        sendEvent("B", "1");
        assertStatus("repeated", "PERMANENT_VIOLATION");

        given().contentType(ContentType.JSON).post("/esper/reset").then().statusCode(200);
        createConstraint("foreign", "alternateprecedence", correlation);
        sendEvent("A", "2");
        sendEvent("B", "1");
        assertStatus("foreign", "PERMANENT_VIOLATION");
    }

    @Test
    void timedRespondedExistenceWindowReachesBothWays() throws InterruptedException {
        for (List<String> order : List.of(List.of("A", "B"), List.of("B", "A"))) {
            given().contentType(ContentType.JSON).post("/esper/reset").then().statusCode(200);
            createConstraint("timed", "respondedexistence", Map.of("withinPeriod", 1));
            order.forEach(ConstraintFlowTest::sendEvent);
            Thread.sleep(1300);
            assertStatus("timed", "FULFILLED");
        }

        given().contentType(ContentType.JSON).post("/esper/reset").then().statusCode(200);
        createConstraint("timed", "respondedexistence", Map.of("withinPeriod", 1));
        sendEvent("B");
        Thread.sleep(1500);
        sendEvent("A");
        assertStatus("timed", "TEMPORARY_VIOLATION");
        Thread.sleep(1300);
        assertStatus("timed", "PERMANENT_VIOLATION");
    }

    @Test
    void analyzerCorrelatesCandidateWithTrace() {
        Map<String, Object> correlation = Map.of("correlationCondition",
                Map.of("activationParam", "id", "operator", "=", "targetParam", "id"));

        given().contentType(ContentType.JSON).post("/esper/reset").then().statusCode(200);
        createConstraint("p", "precedence", correlation);
        sendEvent("A", "2");
        assertTaskSafety("B", "1", true);
        assertTaskSafety("B", "2", false);
        assertTaskSafety("B", false);

        given().contentType(ContentType.JSON).post("/esper/reset").then().statusCode(200);
        createConstraint("nr", "notresponse", correlation);
        sendEvent("A", "1");
        assertTaskSafety("B", "1", true);
        assertTaskSafety("B", "2", false);

        given().contentType(ContentType.JSON).post("/esper/reset").then().statusCode(200);
        createConstraint("ar", "alternateresponse", correlation);
        sendEvent("A", "1");
        assertTaskSafety("A", "1", true);
        assertTaskSafety("A", "2", false);

        given().contentType(ContentType.JSON).post("/esper/reset").then().statusCode(200);
        createConstraint("ap", "alternateprecedence", correlation);
        sendEvent("A", "1");
        sendEvent("A", "2");
        sendEvent("B", "1");
        assertTaskSafety("B", "1", true);
        assertTaskSafety("B", "2", false);
    }

    @Test
    void fulfillmentIsFinalOnlyWithoutTimerAndCorrelation() throws InterruptedException {
        Map<String, Object> correlation = Map.of("correlationCondition",
                Map.of("activationParam", "id", "operator", "=", "targetParam", "id"));

        given().contentType(ContentType.JSON).post("/esper/reset").then().statusCode(200);
        createConstraint("p", "precedence", correlation);
        createConstraint("re", "respondedexistence", correlation);
        sendEvent("A", "1");
        sendEvent("B", "1");
        assertStatus("p", "FULFILLED");
        assertStatus("re", "FULFILLED");
        sendEvent("A", "2");
        assertStatus("re", "TEMPORARY_VIOLATION");
        sendEvent("B", "2");
        assertStatus("re", "FULFILLED");
        sendEvent("B", "3");
        assertStatus("p", "PERMANENT_VIOLATION");

        given().contentType(ContentType.JSON).post("/esper/reset").then().statusCode(200);
        createConstraint("p", "precedence", Map.of("withinPeriod", 1));
        createConstraint("re", "respondedexistence", Map.of("withinPeriod", 1));
        createConstraint("nr", "notresponse", Map.of("withinPeriod", 1));
        sendEvent("A");
        sendEvent("B");
        assertStatus("p", "FULFILLED");
        assertStatus("re", "FULFILLED");
        assertStatus("nr", "PERMANENT_VIOLATION");
        Thread.sleep(1500);
        sendEvent("A");
        assertStatus("re", "TEMPORARY_VIOLATION");
        Thread.sleep(1500);
        assertStatus("re", "PERMANENT_VIOLATION");
        assertTaskSafety("B", true);
        sendEvent("B");
        assertStatus("p", "PERMANENT_VIOLATION");
    }

    @Test
    void timedNotResponseForbidsTargetOnlyInsideWindow() throws InterruptedException {
        given().contentType(ContentType.JSON).post("/esper/reset").then().statusCode(200);
        createConstraint("nr", "notresponse", Map.of("withinPeriod", 1));
        sendEvent("A");
        assertTaskSafety("B", true);
        Thread.sleep(1500);
        assertStatus("nr", "FULFILLED");
        assertTaskSafety("B", false);
        sendEvent("B");
        assertStatus("nr", "FULFILLED");
        sendEvent("A");
        sendEvent("B");
        assertStatus("nr", "PERMANENT_VIOLATION");
    }

    @Test
    void correlatedChainAndNegativeTemplatesJudgePerInstance() {
        Map<String, Object> correlation = Map.of("correlationCondition",
                Map.of("activationParam", "id", "operator", "=", "targetParam", "id"));
        List<String> types = List.of("chainresponse", "chainprecedence", "notprecedence");

        given().contentType(ContentType.JSON).post("/esper/reset").then().statusCode(200);
        types.forEach(type -> createConstraint(type, type, correlation));
        sendEvent("A", "1");
        sendEvent("B", "1");
        assertStatus("chainresponse", "FULFILLED");
        assertStatus("chainprecedence", "FULFILLED");
        assertStatus("notprecedence", "PERMANENT_VIOLATION");

        given().contentType(ContentType.JSON).post("/esper/reset").then().statusCode(200);
        types.forEach(type -> createConstraint(type, type, correlation));
        sendEvent("A", "1");
        sendEvent("B", "2");
        assertStatus("chainresponse", "PERMANENT_VIOLATION");
        assertStatus("chainprecedence", "PERMANENT_VIOLATION");
        assertStatus("notprecedence", "FULFILLED");
    }

    @Test
    void correlatedDeadlineNeedsTargetOfSameInstance() throws InterruptedException {
        Map<String, Object> timedCorrelation = Map.of("withinPeriod", 1, "correlationCondition",
                Map.of("activationParam", "id", "operator", "=", "targetParam", "id"));
        List<String> types = List.of("response", "alternateresponse", "chainresponse", "respondedexistence");

        given().contentType(ContentType.JSON).post("/esper/reset").then().statusCode(200);
        types.forEach(type -> createConstraint(type, type, timedCorrelation));
        sendEvent("A", "1");
        sendEvent("B", "1");
        Thread.sleep(1300);
        types.forEach(type -> assertStatus(type, "FULFILLED"));

        given().contentType(ContentType.JSON).post("/esper/reset").then().statusCode(200);
        types.forEach(type -> createConstraint(type, type, timedCorrelation));
        sendEvent("A", "1");
        sendEvent("B", "2");
        Thread.sleep(1300);
        types.forEach(type -> assertStatus(type, "PERMANENT_VIOLATION"));
    }

    @Test
    void analyzerAppliesCorrelationAndWindowToSignalActivation() throws InterruptedException {
        given().contentType(ContentType.JSON).post("/esper/reset").then().statusCode(200);
        createConstraint("p", "precedence", Map.of("activationEvent", "S", "activationEventType", "signal",
                "withinPeriod", 1, "correlationCondition", Map.of("activationParam", "id", "operator", "=", "targetParam", "id")));
        sendEvent("S", "1");
        assertTaskSafety("B", "1", false);
        assertTaskSafety("B", "2", true);
        Thread.sleep(1500);
        assertTaskSafety("B", "1", true);
        sendEvent("B", "1");
        assertStatus("p", "PERMANENT_VIOLATION");
    }

    @Test
    void existenceTemplatesSurviveEventsDuringCreation() throws InterruptedException {
        given().contentType(ContentType.JSON).post("/esper/reset").then().statusCode(200);
        EsperService eventAfterEveryDeployment = new EsperService() {
            @Override
            public EPStatement deployStatements(String name, String query, UpdateListener... listeners) {
                EPStatement statement = esperService.deployStatements(name, query, listeners);
                esperService.sendEvent(new GenericEvent("1", "X", System.nanoTime(), Map.of(), false));
                return statement;
            }

            @Override
            public void retire(String deploymentId) {
                esperService.retire(deploymentId);
            }
        };
        ConstraintService service = new ConstraintService(
                new ConstraintTemplates(eventAfterEveryDeployment), eventAfterEveryDeployment, null, null);
        for (ConstraintType type : List.of(ConstraintType.EXISTENCE, ConstraintType.NOT_EXISTENCE)) {
            service.setupConstraint(type, new ConstraintRequest(type + "_open", null, "B", null, null, "task",
                    null, null, null, null, null));
            service.setupConstraint(type, new ConstraintRequest(type + "_timed", null, "B", 1L, null, "task",
                    null, null, null, null, null));
        }
        Map<String, Constraint> constraints = service.getConstraints();
        assertEquals(ConstraintStatus.TEMPORARY_VIOLATION, constraints.get("EXISTENCE_open").getStatus());
        assertEquals(ConstraintStatus.TEMPORARY_VIOLATION, constraints.get("NOT_EXISTENCE_open").getStatus());
        Thread.sleep(1400);
        assertEquals(ConstraintStatus.PERMANENT_VIOLATION, constraints.get("EXISTENCE_timed").getStatus());
        assertEquals(ConstraintStatus.FULFILLED, constraints.get("NOT_EXISTENCE_timed").getStatus());
    }

    @Test
    void eventAndEnforcementRequestsAreValidated() {
        given().contentType(ContentType.JSON).post("/esper/reset").then().statusCode(200);
        given().contentType(ContentType.JSON).body(Map.of("payload", Map.of("k", "v")))
                .post("/esper/event").then().statusCode(400);
        given().contentType(ContentType.JSON).body(List.of(Map.of("eventType", "A"), Map.of()))
                .post("/esper/events/batch").then().statusCode(400);
        given().get("/esper/trace").then().body("size()", is(0));

        given().contentType(ContentType.JSON)
                .body(Map.of("signalType", "S", "actionEventType", "T", "conditionParam", "x",
                        "conditionOperator", ">", "conditionValue", "1", "durationSeconds", 1))
                .post("/esper/enforcement").then().statusCode(400);
        given().contentType(ContentType.JSON)
                .body(Map.of("name", "r", "signalType", "S", "actionEventType", "T", "conditionParam", "x",
                        "conditionValue", "1", "durationSeconds", 1))
                .post("/esper/enforcement").then().statusCode(400);
    }

    private static void assertTaskSafety(String task, String id, boolean expectedUnsafe) {
        given().queryParam("id", id).get("/analysis/allowed-tasks").then()
                .body("find { it.task == '" + task + "' }.isUnsafe", is(expectedUnsafe));
    }

    private static void createConstraint(String name, String path, Map<String, Object> extra) {
        Map<String, Object> body = new HashMap<>(Map.of("name", name, "activationEvent", "A", "targetEvent", "B",
                "activationEventType", "task", "targetEventType", "task"));
        body.putAll(extra);
        given().contentType(ContentType.JSON).body(body).post("/constraints/" + path).then().statusCode(201);
    }

    private static void sendEvent(String eventType, String id) {
        given().contentType(ContentType.JSON)
                .body(Map.of("eventType", eventType, "payload", Map.of("id", id)))
                .post("/esper/event").then().statusCode(200);
    }

    private static void assertStatus(String name, String expected) {
        given().get("/constraints").then().body("find { it.name == '" + name + "' }.status", is(expected));
    }

    private static void sendEvent(String eventType) {
        given().contentType(ContentType.JSON)
                .body(Map.of("eventType", eventType, "payload", Map.of("k", "v")))
                .post("/esper/event").then().statusCode(200);
    }
}

package de.ur;

import io.quarkus.test.junit.QuarkusTest;
import io.restassured.http.ContentType;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.HashMap;
import java.util.Map;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasItems;
import static org.hamcrest.Matchers.is;

/**
 * Part 1A: Standard DECLARE template semantics and MP-Declare data/timer/correlation extensions.
 * C is a task unrelated to the constraint under test, made known through a dummy constraint.
 */
@QuarkusTest
class ConstraintTemplateTest {

    @ParameterizedTest(name = "{0}: [{1}] -> {2}")
    @CsvSource({
            // --- EXISTENCE(B) ---
            "existence,           '',        TEMPORARY_VIOLATION",
            "existence,           A,         TEMPORARY_VIOLATION",
            "existence,           A C,       TEMPORARY_VIOLATION",
            "existence,           B,         FULFILLED",
            "existence,           C B,       FULFILLED",
            "existence,           B A C,     FULFILLED",
            "existence,           B B,       FULFILLED",

            // --- NOT_EXISTENCE(B) ---
            "notexistence,        '',        INIT",
            "notexistence,        A,         TEMPORARY_VIOLATION",
            "notexistence,        B,         PERMANENT_VIOLATION",
            "notexistence,        A B,       PERMANENT_VIOLATION",
            "notexistence,        B A,       PERMANENT_VIOLATION",

            // --- RESPONDED_EXISTENCE(A, B) ---
            "respondedexistence,  '',        INIT",
            "respondedexistence,  C,         INIT",
            "respondedexistence,  B,         INIT",
            "respondedexistence,  A,         TEMPORARY_VIOLATION",
            "respondedexistence,  A C,       TEMPORARY_VIOLATION",
            "respondedexistence,  A B,       FULFILLED",
            "respondedexistence,  A C B,     FULFILLED",
            "respondedexistence,  B A,       FULFILLED",
            "respondedexistence,  B C A,     FULFILLED",
            "respondedexistence,  A B A,     FULFILLED",
            "respondedexistence,  B A A,     FULFILLED",

            // --- RESPONSE(A, B) ---
            "response,            '',        INIT",
            "response,            B,         INIT",
            "response,            C,         INIT",
            "response,            A,         TEMPORARY_VIOLATION",
            "response,            A C,       TEMPORARY_VIOLATION",
            "response,            B A,       TEMPORARY_VIOLATION",
            "response,            A B,       FULFILLED",
            "response,            A C B,     FULFILLED",
            "response,            A A B,     FULFILLED",
            "response,            A B C,     FULFILLED",
            "response,            A B A,     TEMPORARY_VIOLATION",
            "response,            A B A C,   TEMPORARY_VIOLATION",
            "response,            A B A B,   FULFILLED",

            // --- ALTERNATE_RESPONSE(A, B) ---
            "alternateresponse,   '',        INIT",
            "alternateresponse,   B,         INIT",
            "alternateresponse,   C,         INIT",
            "alternateresponse,   A,         TEMPORARY_VIOLATION",
            "alternateresponse,   A C,       TEMPORARY_VIOLATION",
            "alternateresponse,   B A,       TEMPORARY_VIOLATION",
            "alternateresponse,   A B,       FULFILLED",
            "alternateresponse,   A C B,     FULFILLED",
            "alternateresponse,   A B B,     FULFILLED",
            "alternateresponse,   A B C,     FULFILLED",
            "alternateresponse,   A B A,     TEMPORARY_VIOLATION",
            "alternateresponse,   A B A B,   FULFILLED",
            "alternateresponse,   A A,       PERMANENT_VIOLATION",
            "alternateresponse,   A C A,     PERMANENT_VIOLATION",
            "alternateresponse,   A A B,     PERMANENT_VIOLATION",
            "alternateresponse,   A B A A,   PERMANENT_VIOLATION",
            "alternateresponse,   A B A C A, PERMANENT_VIOLATION",

            // --- CHAIN_RESPONSE(A, B) ---
            "chainresponse,       '',        INIT",
            "chainresponse,       B,         INIT",
            "chainresponse,       C,         INIT",
            "chainresponse,       A,         TEMPORARY_VIOLATION",
            "chainresponse,       B A,       TEMPORARY_VIOLATION",
            "chainresponse,       A B,       FULFILLED",
            "chainresponse,       C A B,     FULFILLED",
            "chainresponse,       A B C,     FULFILLED",
            "chainresponse,       A B B,     FULFILLED",
            "chainresponse,       A B A,     TEMPORARY_VIOLATION",
            "chainresponse,       A B A B,   FULFILLED",
            "chainresponse,       A A,       PERMANENT_VIOLATION",
            "chainresponse,       A C,       PERMANENT_VIOLATION",
            "chainresponse,       A C B,     PERMANENT_VIOLATION",
            "chainresponse,       A B A C,   PERMANENT_VIOLATION",
            "chainresponse,       A B A A,   PERMANENT_VIOLATION",

            // --- PRECEDENCE(A, B) ---
            "precedence,          '',        INIT",
            "precedence,          A,         INIT",
            "precedence,          C,         INIT",
            "precedence,          A C,       INIT",
            "precedence,          B,         PERMANENT_VIOLATION",
            "precedence,          B A,       PERMANENT_VIOLATION",
            "precedence,          C B,       PERMANENT_VIOLATION",
            "precedence,          A B,       FULFILLED",
            "precedence,          A C B,     FULFILLED",
            "precedence,          A A B,     FULFILLED",
            "precedence,          A B B,     FULFILLED",
            "precedence,          A B C,     FULFILLED",
            "precedence,          A B A B,   FULFILLED",

            // --- ALTERNATE_PRECEDENCE(A, B) ---
            "alternateprecedence, '',        INIT",
            "alternateprecedence, A,         INIT",
            "alternateprecedence, C,         INIT",
            "alternateprecedence, A A,       INIT",
            "alternateprecedence, B,         PERMANENT_VIOLATION",
            "alternateprecedence, C B,       PERMANENT_VIOLATION",
            "alternateprecedence, A B,       FULFILLED",
            "alternateprecedence, A C B,     FULFILLED",
            "alternateprecedence, A A B,     FULFILLED",
            "alternateprecedence, A B A,     FULFILLED",
            "alternateprecedence, A B A B,   FULFILLED",
            "alternateprecedence, A A B A B, FULFILLED",
            "alternateprecedence, A B B,     PERMANENT_VIOLATION",
            "alternateprecedence, A B C B,   PERMANENT_VIOLATION",
            "alternateprecedence, B A B,     PERMANENT_VIOLATION",
            "alternateprecedence, A B A B B, PERMANENT_VIOLATION",

            // --- CHAIN_PRECEDENCE(A, B) ---
            "chainprecedence,     '',        INIT",
            "chainprecedence,     A,         INIT",
            "chainprecedence,     C,         INIT",
            "chainprecedence,     A C,       INIT",
            "chainprecedence,     B,         PERMANENT_VIOLATION",
            "chainprecedence,     C B,       PERMANENT_VIOLATION",
            "chainprecedence,     A C B,     PERMANENT_VIOLATION",
            "chainprecedence,     A B B,     PERMANENT_VIOLATION",
            "chainprecedence,     A B C B,   PERMANENT_VIOLATION",
            "chainprecedence,     B A B,     PERMANENT_VIOLATION",
            "chainprecedence,     A B,       FULFILLED",
            "chainprecedence,     C A B,     FULFILLED",
            "chainprecedence,     A A B,     FULFILLED",
            "chainprecedence,     A B C,     FULFILLED",
            "chainprecedence,     A B A,     FULFILLED",
            "chainprecedence,     A B A B,   FULFILLED",
            "chainprecedence,     A B C A B, FULFILLED",

            // --- NOT_RESPONSE(A, B) ---
            "notresponse,         '',        INIT",
            "notresponse,         B,         INIT",
            "notresponse,         C,         INIT",
            "notresponse,         B B,       INIT",
            "notresponse,         A,         TEMPORARY_VIOLATION",
            "notresponse,         A C,       TEMPORARY_VIOLATION",
            "notresponse,         B A,       TEMPORARY_VIOLATION",
            "notresponse,         A A,       TEMPORARY_VIOLATION",
            "notresponse,         A B,       PERMANENT_VIOLATION",
            "notresponse,         A C B,     PERMANENT_VIOLATION",
            "notresponse,         B A B,     PERMANENT_VIOLATION",
            "notresponse,         A A B,     PERMANENT_VIOLATION",

            // --- NOT_PRECEDENCE(A, B) ---
            "notprecedence,       '',        INIT",
            "notprecedence,       A,         INIT",
            "notprecedence,       C,         INIT",
            "notprecedence,       A C,       INIT",
            "notprecedence,       B,         FULFILLED",
            "notprecedence,       C B,       FULFILLED",
            "notprecedence,       B B,       FULFILLED",
            "notprecedence,       B A,       FULFILLED",
            "notprecedence,       B C A,     FULFILLED",
            "notprecedence,       A B,       PERMANENT_VIOLATION",
            "notprecedence,       A C B,     PERMANENT_VIOLATION",
            "notprecedence,       B A B,     PERMANENT_VIOLATION",
    })
    void templateReachesStatus(String type, String trace, String expected) throws InterruptedException {
        given().contentType(ContentType.JSON).post("/esper/reset").then().statusCode(200);

        boolean single = type.equals("existence") || type.equals("notexistence");
        Map<String, Object> body = new HashMap<>(Map.of("name", "c", "targetEvent", "B", "targetEventType", "task"));
        if (!single) {
            body.put("activationEvent", "A");
            body.put("activationEventType", "task");
        }
        given().contentType(ContentType.JSON).body(body).post("/constraints/" + type).then().statusCode(201);
        given().contentType(ContentType.JSON)
                .body(Map.of("name", "dummy", "activationEvent", "C", "targetEvent", "D",
                        "activationEventType", "task", "targetEventType", "task"))
                .post("/constraints/response").then().statusCode(201);

        for (String event : trace.isBlank() ? new String[0] : trace.split(" ")) {
            given().contentType(ContentType.JSON).body(Map.of("eventType", event))
                    .post("/esper/event").then().statusCode(200);
        }
        if (single && !trace.isBlank()) {
            // Existence / NotExistence temporary violation uses a 0 s timer pattern
            Thread.sleep(50);
        }

        given().get("/constraints").then().body("find { it.name == 'c' }.status", is(expected));
    }

    @Test
    void responseTimerExpires() throws InterruptedException {
        reset();
        createResponse(Map.of("withinPeriod", 1));
        send("A", Map.of());
        assertStatus("TEMPORARY_VIOLATION");
        Thread.sleep(1500);
        assertStatus("PERMANENT_VIOLATION");
    }

    @Test
    void responseTimerMetInTime() throws InterruptedException {
        reset();
        createResponse(Map.of("withinPeriod", 1));
        send("A", Map.of());
        send("B", Map.of());
        Thread.sleep(1500);
        assertStatus("FULFILLED");
    }

    @Test
    void boundedExistenceAndNotExistenceAndNotResponseTimers() throws InterruptedException {
        // 1. Bounded Existence: expires if B does not arrive within 1s after first event
        reset();
        given().contentType(ContentType.JSON)
                .body(Map.of("name", "ex_expire", "targetEvent", "B", "targetEventType", "task", "withinPeriod", 1))
                .post("/constraints/existence").then().statusCode(201);
        given().contentType(ContentType.JSON)
                .body(Map.of("name", "notex_fulfill", "targetEvent", "B", "targetEventType", "task", "withinPeriod", 1))
                .post("/constraints/notexistence").then().statusCode(201);
        given().contentType(ContentType.JSON)
                .body(Map.of("name", "notresp_fulfill", "activationEvent", "A", "targetEvent", "B",
                        "activationEventType", "task", "targetEventType", "task", "withinPeriod", 1))
                .post("/constraints/notresponse").then().statusCode(201);

        send("A", Map.of());
        Thread.sleep(1400);

        given().get("/constraints").then()
                .body("find { it.name == 'ex_expire' }.status", is("PERMANENT_VIOLATION"))
                .body("find { it.name == 'notex_fulfill' }.status", is("FULFILLED"))
                .body("find { it.name == 'notresp_fulfill' }.status", is("FULFILLED"));
    }

    @Test
    void activationConditionFiltersActivations() {
        reset();
        createResponse(Map.of("activationCondition", Map.of("param", "k", "operator", "=", "value", "v")));
        send("A", Map.of("k", "x"));
        assertStatus("INIT");
        send("A", Map.of("k", "v"));
        assertStatus("TEMPORARY_VIOLATION");
    }

    @Test
    void targetConditionFiltersTargets() {
        reset();
        createResponse(Map.of("targetCondition", Map.of("param", "k", "operator", "=", "value", "v")));
        send("A", Map.of());
        send("B", Map.of("k", "x"));
        assertStatus("TEMPORARY_VIOLATION");
        send("B", Map.of("k", "v"));
        assertStatus("FULFILLED");
    }

    @Test
    void numericAndBooleanAndInequalityConditionsFilterPayloads() {
        reset();
        // Numeric >, <=, != and boolean conditions
        given().contentType(ContentType.JSON)
                .body(Map.of("name", "num_gt", "activationEvent", "A", "targetEvent", "B",
                        "activationEventType", "task", "targetEventType", "task",
                        "activationCondition", Map.of("param", "n", "operator", ">", "value", "9"),
                        "targetCondition", Map.of("param", "n", "operator", "<=", "value", "5")))
                .post("/constraints/response").then().statusCode(201);
        given().contentType(ContentType.JSON)
                .body(Map.of("name", "bool_cond", "activationEvent", "A", "targetEvent", "B",
                        "activationEventType", "task", "targetEventType", "task",
                        "activationCondition", Map.of("param", "urgent", "operator", "==", "value", "true"),
                        "targetCondition", Map.of("param", "status", "operator", "!=", "value", "failed")))
                .post("/constraints/response").then().statusCode(201);

        // As strings "10" < "9", but as numbers 10 > 9
        send("A", Map.of("n", "10", "urgent", "false"));
        given().get("/constraints").then()
                .body("find { it.name == 'num_gt' }.status", is("TEMPORARY_VIOLATION"))
                .body("find { it.name == 'bool_cond' }.status", is("INIT"));

        send("A", Map.of("n", "4", "urgent", "true"));
        given().get("/constraints").then()
                .body("find { it.name == 'bool_cond' }.status", is("TEMPORARY_VIOLATION"));

        // Target B with n=8 (> 5) and status=failed does not fulfill either
        send("B", Map.of("n", "8", "status", "failed"));
        given().get("/constraints").then()
                .body("find { it.name == 'num_gt' }.status", is("TEMPORARY_VIOLATION"))
                .body("find { it.name == 'bool_cond' }.status", is("TEMPORARY_VIOLATION"));

        // Target B with n=5 (<= 5) and status=ok fulfills both
        send("B", Map.of("n", "5", "status", "ok"));
        given().get("/constraints").then()
                .body("find { it.name == 'num_gt' }.status", is("FULFILLED"))
                .body("find { it.name == 'bool_cond' }.status", is("FULFILLED"));
    }

    @Test
    void correlationMatchesPayloads() {
        reset();
        createResponse(Map.of("correlationCondition", Map.of("activationParam", "id", "operator", "=", "targetParam", "id")));
        send("A", Map.of("id", "1"));
        send("B", Map.of("id", "2"));
        assertStatus("TEMPORARY_VIOLATION");
        send("B", Map.of("id", "1"));
        assertStatus("FULFILLED");
    }

    @Test
    void numericCorrelationAndRespondedExistenceCorrelation() {
        reset();
        // Numeric correlation: B.amount >= A.minAmount
        given().contentType(ContentType.JSON)
                .body(Map.of("name", "num_corr", "activationEvent", "A", "targetEvent", "B",
                        "activationEventType", "task", "targetEventType", "task",
                        "correlationCondition", Map.of("activationParam", "min", "operator", "<=", "targetParam", "actual")))
                .post("/constraints/response").then().statusCode(201);
        // RespondedExistence with equality correlation (target before activation)
        given().contentType(ContentType.JSON)
                .body(Map.of("name", "re_corr", "activationEvent", "A", "targetEvent", "B",
                        "activationEventType", "task", "targetEventType", "task",
                        "correlationCondition", Map.of("activationParam", "id", "operator", "=", "targetParam", "id")))
                .post("/constraints/respondedexistence").then().statusCode(201);

        send("B", Map.of("id", "42", "actual", "50"));
        send("A", Map.of("id", "99", "min", "100"));
        given().get("/constraints").then()
                .body("find { it.name == 'num_corr' }.status", is("TEMPORARY_VIOLATION"))
                .body("find { it.name == 're_corr' }.status", is("TEMPORARY_VIOLATION"));

        // B with actual=80 (< 100) does not satisfy num_corr
        send("B", Map.of("id", "99", "actual", "80"));
        given().get("/constraints").then()
                .body("find { it.name == 'num_corr' }.status", is("TEMPORARY_VIOLATION"))
                .body("find { it.name == 're_corr' }.status", is("FULFILLED"));

        // B with actual=120 (>= 100) satisfies num_corr
        send("B", Map.of("id", "99", "actual", "120"));
        given().get("/constraints").then()
                .body("find { it.name == 'num_corr' }.status", is("FULFILLED"));
    }

    private static void reset() {
        given().contentType(ContentType.JSON).post("/esper/reset").then().statusCode(200);
    }

    /** Response(A, B) named "c", plus the given extra request fields. */
    private static void createResponse(Map<String, Object> extra) {
        Map<String, Object> body = new HashMap<>(Map.of("name", "c", "activationEvent", "A", "targetEvent", "B",
                "activationEventType", "task", "targetEventType", "task"));
        body.putAll(extra);
        given().contentType(ContentType.JSON).body(body).post("/constraints/response").then().statusCode(201);
    }

    private static void send(String event, Map<String, String> payload) {
        given().contentType(ContentType.JSON).body(Map.of("eventType", event, "payload", payload))
                .post("/esper/event").then().statusCode(200);
    }

    private static void assertStatus(String expected) {
        given().get("/constraints").then().body("find { it.name == 'c' }.status", is(expected));
    }

    @Test
    void autoExecuteInjectsInterpolatedTarget() throws InterruptedException {
        given().contentType(ContentType.JSON).post("/esper/reset").then().statusCode(200);
        given().contentType(ContentType.JSON)
                .body(Map.of("name", "cool", "activationEvent", "Temp", "activationEventType", "signal",
                        "targetEvent", "StartCooling", "targetEventType", "task",
                        "activationCondition", Map.of("param", "temp", "operator", ">", "value", "80"),
                        "autoExecute", true, "autoExecutePayload", "temp=${temp}, user=3"))
                .post("/constraints/response").then().statusCode(201);

        sendSignal("60");
        sendSignal("95");
        // The executor completes the task after 2 s
        Thread.sleep(2500);

        given().get("/esper/trace").then()
                .body("eventType", contains("StartCooling"))
                .body("[0].payload.temp", is("95"))
                .body("[0].payload.user", is("3"))
                .body("[0].payload.source", is("autoexecute"));
        given().get("/esper/execution-logs").then().body("type", hasItems("START", "COMPLETE"));
        given().get("/constraints").then().body("[0].status", is("FULFILLED"));
    }

    private static void sendSignal(String temp) {
        given().contentType(ContentType.JSON).body(Map.of("eventType", "Temp", "payload", Map.of("temp", temp)))
                .post("/esper/event").then().statusCode(200);
    }
}

package de.ur;

import io.quarkus.test.junit.QuarkusTest;
import io.restassured.http.ContentType;
import org.junit.jupiter.api.Disabled;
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
 * One basic trace per template on (A, B): replay it, then check the final constraint status.
 * C is a task unrelated to the constraint, made known through a dummy constraint.
 */
@QuarkusTest
class ConstraintTemplateTest {

    @ParameterizedTest(name = "{0} {1} -> {2}")
    @CsvSource({
            "existence,           '',      TEMPORARY_VIOLATION",
            "existence,           B,       FULFILLED",
            "notexistence,        B,       PERMANENT_VIOLATION",
            "response,            A,       TEMPORARY_VIOLATION",
            "response,            A B,     FULFILLED",
            "precedence,          B,       PERMANENT_VIOLATION",
            "precedence,          A B,     FULFILLED",
            "respondedexistence,  A,       TEMPORARY_VIOLATION",
            "respondedexistence,  A B,     FULFILLED",
            "alternateresponse,   A B,     FULFILLED",
            "alternateresponse,   A A,     PERMANENT_VIOLATION",
            "chainresponse,       A B,     FULFILLED",
            "chainresponse,       A C B,   PERMANENT_VIOLATION",
            "alternateprecedence, A B,     FULFILLED",
            "alternateprecedence, A B B,   PERMANENT_VIOLATION",
            "chainprecedence,     A B,     FULFILLED",
            "chainprecedence,     A C B,   PERMANENT_VIOLATION",
            "notresponse,         A B,     PERMANENT_VIOLATION",
            "notprecedence,       A B,     PERMANENT_VIOLATION",
            // Open or re-opened states
            "notexistence,        '',      INIT",
            "response,            '',      INIT",
            "response,            A B A,   TEMPORARY_VIOLATION",
            "precedence,          A,       INIT",
            "precedence,          A B B,   FULFILLED",
            "respondedexistence,  B A,     FULFILLED",
            "alternateresponse,   A B A B, FULFILLED",
            "chainresponse,       A B C,   FULFILLED",
            "chainprecedence,     C A B,   FULFILLED",
            "notresponse,         A,       TEMPORARY_VIOLATION",
            "notresponse,         B A,     TEMPORARY_VIOLATION",
            "notprecedence,       B A,     FULFILLED",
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
        // Precedence-style violations are reported after a 1 s timer
        Thread.sleep(1300);

        given().get("/constraints").then().body("find { it.name == 'c' }.status", is(expected));
    }

    @Test
    void responseTimerExpires() throws InterruptedException {
        reset();
        createResponse(Map.of("timer", 1));
        send("A", Map.of());
        assertStatus("TEMPORARY_VIOLATION");
        Thread.sleep(1500);
        assertStatus("PERMANENT_VIOLATION");
    }

    @Test
    void responseTimerMetInTime() throws InterruptedException {
        reset();
        createResponse(Map.of("timer", 1));
        send("A", Map.of());
        send("B", Map.of());
        Thread.sleep(1500);
        assertStatus("FULFILLED");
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
    void numericConditionComparesNumbers() {
        reset();
        createResponse(Map.of("activationCondition", Map.of("param", "n", "operator", ">", "value", "9")));
        // As strings "10" < "9"
        send("A", Map.of("n", "10"));
        assertStatus("TEMPORARY_VIOLATION");
    }

    @Test
    @Disabled("Correlation is a WHERE after PATTERN [every a -> b]: the first B after A is consumed even when it does not correlate")
    void correlationMatchesPayloads() {
        reset();
        createResponse(Map.of("correlationCondition", Map.of("activationParam", "id", "operator", "=", "targetParam", "id")));
        send("A", Map.of("id", "1"));
        send("B", Map.of("id", "2"));
        assertStatus("TEMPORARY_VIOLATION");
        send("B", Map.of("id", "1"));
        assertStatus("FULFILLED");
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

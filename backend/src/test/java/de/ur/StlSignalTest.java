package de.ur;

import io.quarkus.test.junit.QuarkusTest;
import io.restassured.http.ContentType;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.hasItems;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.notNullValue;

/**
 * Part 2: Signal Temporal Logic (STL) over continuous signals and hybrid signal-task DECLARE constraints.
 */
@QuarkusTest
class StlSignalTest {

    /**
     * Tests atomic signal predicates mu := f(x) ~ c across numeric (decimals, negatives),
     * boolean, and string operators, as well as /esper/signals state tracking.
     */
    @Test
    void atomicSignalPredicatesAndSignalStateTracking() {
        reset();

        // Numeric <= with negative threshold: CryoTemp[temp <= -195.5] -> LockChamber
        createConstraint("cryo", "response", Map.of(
                "activationEvent", "CryoTemp", "activationEventType", "signal",
                "targetEvent", "LockChamber", "targetEventType", "task",
                "activationCondition", Map.of("param", "temp", "operator", "<=", "value", "-195.5")
        ));

        // Boolean signal predicate:SmokeDetector[alarm == true] -> Evacuate
        createConstraint("smoke", "response", Map.of(
                "activationEvent", "SmokeDetector", "activationEventType", "signal",
                "targetEvent", "Evacuate", "targetEventType", "task",
                "activationCondition", Map.of("param", "alarm", "operator", "==", "value", "true")
        ));

        // String inequality predicate: ModeSignal[state != idle] -> Monitor
        createConstraint("mode", "response", Map.of(
                "activationEvent", "ModeSignal", "activationEventType", "signal",
                "targetEvent", "Monitor", "targetEventType", "task",
                "activationCondition", Map.of("param", "state", "operator", "!=", "value", "idle")
        ));

        // Out-of-range signals do not activate
        sendEvent("CryoTemp", Map.of("temp", "-180.0", "unit", "C"));
        sendEvent("SmokeDetector", Map.of("alarm", "false"));
        sendEvent("ModeSignal", Map.of("state", "idle"));

        assertStatus("cryo", "INIT");
        assertStatus("smoke", "INIT");
        assertStatus("mode", "INIT");
        given().get("/constraints").then()
                .body("find { it.name == 'smoke' }.activationEvent.type", is("SIGNAL"))
                .body("find { it.name == 'smoke' }.targetEvent.type", is("TASK"))
                .body("find { it.name == 'smoke' }.activationCondition.operator", is("="));

        // Latest signal states are tracked per signal in /esper/signals
        given().get("/esper/signals").then()
                .body("CryoTemp.temp", is("-180.0"))
                .body("CryoTemp.unit", is("C"))
                .body("SmokeDetector.alarm", is("false"))
                .body("ModeSignal.state", is("idle"));

        // Matching signal predicates trigger activation
        sendEvent("CryoTemp", Map.of("temp", "-196.2", "unit", "C"));
        sendEvent("SmokeDetector", Map.of("alarm", "true"));
        sendEvent("ModeSignal", Map.of("state", "active"));

        assertStatus("cryo", "TEMPORARY_VIOLATION");
        assertStatus("smoke", "TEMPORARY_VIOLATION");
        assertStatus("mode", "TEMPORARY_VIOLATION");

        // Completing target tasks fulfills all three
        sendEvent("LockChamber", Map.of());
        sendEvent("Evacuate", Map.of());
        sendEvent("Monitor", Map.of());

        assertStatus("cryo", "FULFILLED");
        assertStatus("smoke", "FULFILLED");
        assertStatus("mode", "FULFILLED");
    }

    /**
     * Tests the STL Globally operator G_[0, T](temp > 80) on a signal activation:
     * a transient spike that drops <= 80 before T seconds is filtered out,
     * whereas a signal sustained > 80 for T seconds triggers activation.
     */
    @Test
    void stlGloballyDurationIgnoresTransientSpikesAndFiresOnSustainedSignal() throws InterruptedException {
        reset();
        createConstraint("sustained_heat", "response", Map.of(
                "activationEvent", "Temp", "activationEventType", "signal",
                "targetEvent", "CoolDown", "targetEventType", "task",
                "activationCondition", Map.of("param", "temp", "operator", ">", "value", "80", "timer", 1)
        ));

        // 1. Transient spike: 90 (> 80) followed quickly by 75 (<= 80) cancels G_[0, 1](temp > 80)
        sendEvent("Temp", Map.of("temp", "90"));
        Thread.sleep(200);
        sendEvent("Temp", Map.of("temp", "75"));
        Thread.sleep(1100);
        assertStatus("sustained_heat", "INIT");

        // 2. Sustained breach: 85 -> 92 (both > 80) held for > 1 s triggers activation
        sendEvent("Temp", Map.of("temp", "85"));
        Thread.sleep(200);
        sendEvent("Temp", Map.of("temp", "92"));
        Thread.sleep(1100);
        assertStatus("sustained_heat", "TEMPORARY_VIOLATION");

        sendEvent("CoolDown", Map.of());
        assertStatus("sustained_heat", "FULFILLED");
    }

    /**
     * Tests pure signal-to-signal STL bounded response G(Temp > 90 -> F_[0, 1](CoolantFlow >= 50))
     * and self-recovery G(Temp > 90 -> F_[0, 1](Temp < 70)).
     */
    @Test
    void stlSignalToSignalBoundedResponseFulfillmentAndExpiration() throws InterruptedException {
        reset();
        // Cross-signal: Temp > 90 requires CoolantFlow >= 50 within 1 s
        createConstraint("flow_response", "response", Map.of(
                "activationEvent", "Temp", "activationEventType", "signal",
                "targetEvent", "CoolantFlow", "targetEventType", "signal",
                "activationCondition", Map.of("param", "temp", "operator", ">", "value", "90"),
                "targetCondition", Map.of("param", "rate", "operator", ">=", "value", "50"),
                "withinPeriod", 1
        ));
        // Same-signal recovery: Temp > 90 requires Temp < 70 within 1 s
        createConstraint("temp_recovery", "response", Map.of(
                "activationEvent", "Temp", "activationEventType", "signal",
                "targetEvent", "Temp", "targetEventType", "signal",
                "activationCondition", Map.of("param", "temp", "operator", ">", "value", "90"),
                "targetCondition", Map.of("param", "temp", "operator", "<", "value", "70"),
                "withinPeriod", 1
        ));

        // Cycle 1: Temp spikes to 95, CoolantFlow reaches 60 and Temp drops to 65 within 1 s -> both FULFILLED
        sendEvent("Temp", Map.of("temp", "95"));
        assertStatus("flow_response", "TEMPORARY_VIOLATION");
        assertStatus("temp_recovery", "TEMPORARY_VIOLATION");

        // Insufficient flow (30 < 50) and insufficient cooling (75 >= 70) keep both pending
        sendEvent("CoolantFlow", Map.of("rate", "30"));
        sendEvent("Temp", Map.of("temp", "75"));
        assertStatus("flow_response", "TEMPORARY_VIOLATION");
        assertStatus("temp_recovery", "TEMPORARY_VIOLATION");

        // Valid target signals arrive in time
        sendEvent("CoolantFlow", Map.of("rate", "60"));
        sendEvent("Temp", Map.of("temp", "65"));
        assertStatus("flow_response", "FULFILLED");
        assertStatus("temp_recovery", "FULFILLED");

        // Wait past the first cycle's 1 s deadline: stays FULFILLED
        Thread.sleep(1200);
        assertStatus("flow_response", "FULFILLED");
        assertStatus("temp_recovery", "FULFILLED");

        // Cycle 2: Temp spikes to 98, only CoolantFlow responds in time; Temp stays high -> temp_recovery expires
        sendEvent("Temp", Map.of("temp", "98"));
        sendEvent("CoolantFlow", Map.of("rate", "55"));
        assertStatus("flow_response", "FULFILLED");
        assertStatus("temp_recovery", "TEMPORARY_VIOLATION");

        Thread.sleep(1300);
        assertStatus("flow_response", "FULFILLED");
        assertStatus("temp_recovery", "PERMANENT_VIOLATION");
    }

    /**
     * Tests task-to-signal response with a sustained STL target condition:
     * Response(StartHeater, Temp[temp >= 70 for 1s]).
     */
    @Test
    void stlTaskToSustainedSignalTargetRequiresTargetDuration() throws InterruptedException {
        reset();
        createConstraint("heat_up", "response", Map.of(
                "activationEvent", "StartHeater", "activationEventType", "task",
                "targetEvent", "Temp", "targetEventType", "signal",
                "targetCondition", Map.of("param", "temp", "operator", ">=", "value", "70", "timer", 1)
        ));

        sendEvent("StartHeater", Map.of());
        assertStatus("heat_up", "TEMPORARY_VIOLATION");

        // Brief spike to 72 followed by drop to 65 before 1 s does not satisfy G_[0, 1](temp >= 70)
        sendEvent("Temp", Map.of("temp", "72"));
        Thread.sleep(200);
        sendEvent("Temp", Map.of("temp", "65"));
        Thread.sleep(1100);
        assertStatus("heat_up", "TEMPORARY_VIOLATION");

        // Sustained temperature >= 70 for 1 s fulfills the constraint
        sendEvent("Temp", Map.of("temp", "74"));
        Thread.sleep(1200);
        assertStatus("heat_up", "FULFILLED");
    }

    /**
     * Tests AnalyzerService task safety (allowed-tasks) when guarded by positive and negative
     * signal constraints, including STL duration tracking and reset on signal contradiction.
     */
    @Test
    void analyzerTracksSignalConditionsAndStlDurationsForTaskSafety() throws InterruptedException {
        reset();
        // Precedence(Temp[temp < 50 for 1s], Restart)
        createConstraint("cool_before_restart", "precedence", Map.of(
                "activationEvent", "Temp", "activationEventType", "signal",
                "targetEvent", "Restart", "targetEventType", "task",
                "activationCondition", Map.of("param", "temp", "operator", "<", "value", "50", "timer", 1)
        ));
        // NotPrecedence(Pressure[bar > 10], OpenHatch)
        createConstraint("safe_pressure", "notprecedence", Map.of(
                "activationEvent", "Pressure", "activationEventType", "signal",
                "targetEvent", "OpenHatch", "targetEventType", "task",
                "activationCondition", Map.of("param", "bar", "operator", ">", "value", "10")
        ));
        // NotResponse(Radiation[sievert >= 5], EnterRoom)
        createConstraint("safe_radiation", "notresponse", Map.of(
                "activationEvent", "Radiation", "activationEventType", "signal",
                "targetEvent", "EnterRoom", "targetEventType", "task",
                "activationCondition", Map.of("param", "sievert", "operator", ">=", "value", "5")
        ));

        // Initially: Restart is blocked (no Temp signal yet), OpenHatch and EnterRoom are safe
        given().get("/analysis/allowed-tasks").then()
                .body("find { it.task == 'Restart' }.isUnsafe", is(true))
                .body("find { it.task == 'Restart' }.unsafeConditions", is(Map.of("Temp.temp", "< 50 for 1s (current: ?)")))
                .body("find { it.task == 'OpenHatch' }.isUnsafe", is(false))
                .body("find { it.task == 'EnterRoom' }.isUnsafe", is(false));

        // High temp (80), safe pressure (8), safe radiation (1)
        sendEvent("Temp", Map.of("temp", "80"));
        sendEvent("Pressure", Map.of("bar", "8"));
        sendEvent("Radiation", Map.of("sievert", "1"));
        given().get("/analysis/allowed-tasks").then()
                .body("find { it.task == 'Restart' }.isUnsafe", is(true))
                .body("find { it.task == 'Restart' }.unsafeConditions", is(Map.of("Temp.temp", "< 50 for 1s (current: 80)")))
                .body("find { it.task == 'OpenHatch' }.isUnsafe", is(false))
                .body("find { it.task == 'EnterRoom' }.isUnsafe", is(false));

        // Temp drops to 40 (< 50), but immediately at t=0 the 1 s duration is not yet met
        sendEvent("Temp", Map.of("temp", "40"));
        given().get("/analysis/allowed-tasks").then()
                .body("find { it.task == 'Restart' }.isUnsafe", is(true))
                .body("find { it.task == 'Restart' }.unsafeConditions", is(Map.of("Temp.temp", "< 50 for 1s (current: 40)")));

        // Temp spikes back to 60 after 200 ms: resets timer tracking
        Thread.sleep(200);
        sendEvent("Temp", Map.of("temp", "60"));
        Thread.sleep(1000);
        given().get("/analysis/allowed-tasks").then()
                .body("find { it.task == 'Restart' }.isUnsafe", is(true));

        // Temp drops to 35 and holds for > 1 s: Restart becomes safe!
        sendEvent("Temp", Map.of("temp", "35"));
        Thread.sleep(1200);
        given().get("/analysis/allowed-tasks").then()
                .body("find { it.task == 'Restart' }.isUnsafe", is(false));

        // Completing Restart fulfills cool_before_restart
        sendEvent("Restart", Map.of());
        assertStatus("cool_before_restart", "FULFILLED");

        // Hazardous Pressure (12 > 10) and Radiation (6 >= 5) immediately block OpenHatch and EnterRoom
        sendEvent("Pressure", Map.of("bar", "12"));
        sendEvent("Radiation", Map.of("sievert", "6"));
        given().get("/analysis/allowed-tasks").then()
                .body("find { it.task == 'OpenHatch' }.isUnsafe", is(true))
                .body("find { it.task == 'OpenHatch' }.violatedBy", contains("safe_pressure"))
                .body("find { it.task == 'EnterRoom' }.isUnsafe", is(true))
                .body("find { it.task == 'EnterRoom' }.violatedBy", contains("safe_radiation"));
    }

    /**
     * Tests ChainResponse with a signal activation: subsequent signal events do not break the chain,
     * while the very next task event must be the target task.
     */
    @Test
    void chainResponseWithSignalActivationIgnoresIntermediateSignalsUntilFirstTask() {
        reset();
        createConstraint("chain_cool", "chainresponse", Map.of(
                "activationEvent", "Temp", "activationEventType", "signal",
                "targetEvent", "StartCooling", "targetEventType", "task",
                "activationCondition", Map.of("param", "temp", "operator", ">", "value", "80")
        ));
        // Register OtherTask as a known task
        createConstraint("dummy", "response", Map.of(
                "activationEvent", "OtherTask", "activationEventType", "task",
                "targetEvent", "StartCooling", "targetEventType", "task"
        ));

        // Signal activates ChainResponse
        sendEvent("Temp", Map.of("temp", "85"));
        assertStatus("chain_cool", "TEMPORARY_VIOLATION");

        // Further signal readings (non-tasks) do not violate ChainResponse
        sendEvent("Temp", Map.of("temp", "90"));
        sendEvent("Temp", Map.of("temp", "70"));
        assertStatus("chain_cool", "TEMPORARY_VIOLATION");

        // Executing the required target task as the first task fulfills ChainResponse
        sendEvent("StartCooling", Map.of());
        assertStatus("chain_cool", "FULFILLED");

        // Re-activate via signal, then execute OtherTask instead of StartCooling -> PERMANENT_VIOLATION
        sendEvent("Temp", Map.of("temp", "95"));
        assertStatus("chain_cool", "TEMPORARY_VIOLATION");
        sendEvent("OtherTask", Map.of());
        assertStatus("chain_cool", "PERMANENT_VIOLATION");
    }

    /**
     * Tests auto-execution triggered by a timed STL signal condition with JSON payload interpolation,
     * and enforcement rule cancellation on transient spikes vs firing on sustained violations.
     */
    @Test
    void stlTimedAutoExecutionAndEnforcementRuleSpikeCancellation() throws InterruptedException {
        reset();
        // 1. Timed STL auto-execute with JSON payload and targetCondition default injection
        createConstraint("auto_vent", "response", Map.of(
                "activationEvent", "Pressure", "activationEventType", "signal",
                "targetEvent", "OpenReliefValve", "targetEventType", "task",
                "activationCondition", Map.of("param", "bar", "operator", ">=", "value", "10", "timer", 1),
                "targetCondition", Map.of("param", "valve", "operator", "=", "value", "main"),
                "autoExecute", true,
                "autoExecutePayload", "{\"measuredBar\": \"${bar}\", \"operator\": \"auto\"}"
        ));

        // Transient pressure spike (12 -> 8 within 200 ms) does not trigger auto-execution
        sendEvent("Pressure", Map.of("bar", "12"));
        Thread.sleep(200);
        sendEvent("Pressure", Map.of("bar", "8"));
        Thread.sleep(1100);
        assertStatus("auto_vent", "INIT");
        given().get("/esper/trace").then().body("$", empty());

        // Sustained pressure (14 bar for > 1 s) triggers auto-execution; task completes 2 s later
        sendEvent("Pressure", Map.of("bar", "14"));
        Thread.sleep(3400);

        assertStatus("auto_vent", "FULFILLED");
        given().get("/esper/trace").then()
                .body("eventType", contains("OpenReliefValve"))
                .body("[0].payload.measuredBar", is("14"))
                .body("[0].payload.operator", is("auto"))
                .body("[0].payload.valve", is("main"))
                .body("[0].payload.source", is("autoexecute"));
        given().get("/esper/execution-logs").then().body("type", hasItems("START", "COMPLETE"));

        // 2. Enforcement rule: transient spike is ignored, sustained breach fires, deletion stops rule
        reset();
        given().contentType(ContentType.JSON)
                .body(Map.of("name", "overheat_rule", "signalType", "Temp", "conditionParam", "value",
                        "conditionOperator", ">", "conditionValue", "100", "durationSeconds", 1,
                        "actionEventType", "EmergencyShutdown"))
                .post("/esper/enforcement").then().statusCode(201);
        // Duplicate rule name is rejected with 409
        given().contentType(ContentType.JSON)
                .body(Map.of("name", "overheat_rule", "signalType", "Temp", "conditionParam", "value",
                        "conditionOperator", ">", "conditionValue", "100", "durationSeconds", 1,
                        "actionEventType", "EmergencyShutdown"))
                .post("/esper/enforcement").then().statusCode(409);

        // Transient spike: 110 followed by 90 after 200 ms does NOT fire EmergencyShutdown
        sendEvent("Temp", Map.of("value", "110"));
        Thread.sleep(200);
        sendEvent("Temp", Map.of("value", "90"));
        Thread.sleep(1100);
        given().get("/esper/trace").then().body("$", empty());

        // Sustained overheat: 115 held for > 1 s fires EmergencyShutdown
        sendEvent("Temp", Map.of("value", "115"));
        Thread.sleep(1300);
        given().get("/esper/trace").then().body("eventType", contains("EmergencyShutdown"));
        given().get("/esper/enforcement").then().body("lastFiredAt[0]", notNullValue());

        // Deleting the enforcement rule removes it
        given().delete("/esper/enforcement/overheat_rule").then().statusCode(200);
        given().get("/esper/enforcement").then().body("$", empty());
    }

    private static void reset() {
        given().contentType(ContentType.JSON).post("/esper/reset").then().statusCode(200);
    }

    private static void createConstraint(String name, String path, Map<String, Object> fields) {
        Map<String, Object> body = new HashMap<>(fields);
        body.put("name", name);
        given().contentType(ContentType.JSON).body(body).post("/constraints/" + path).then().statusCode(201);
    }

    private static void sendEvent(String eventType, Map<String, String> payload) {
        given().contentType(ContentType.JSON)
                .body(Map.of("eventType", eventType, "payload", payload))
                .post("/esper/event").then().statusCode(200);
    }

    private static void assertStatus(String name, String expected) {
        given().get("/constraints").then().body("find { it.name == '" + name + "' }.status", is(expected));
    }
}


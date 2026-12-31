package de.ur;

import de.ur.service.TraceService;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;

class TraceServiceTest {

    @Test
    void concurrentAddsAreKeptAndReturnedListsDoNotChange() throws InterruptedException {
        TraceService service = new TraceService();
        service.addToTrace("first", Map.of());
        service.logExecution("START", "c", "first", "m", Map.of());
        var trace = service.getTrace();
        var logs = service.getExecutionLogs();

        var threads = IntStream.range(0, 8).mapToObj(t -> new Thread(() -> {
            for (int i = 0; i < 5000; i++) {
                service.addToTrace(t + "-" + i, Map.of());
                service.logExecution("START", "c", t + "-" + i, "m", Map.of());
            }
        })).toList();
        threads.forEach(Thread::start);
        for (Thread thread : threads) {
            thread.join();
        }

        assertEquals(40001, service.getTrace().stream().map(e -> e.eventType()).distinct().count());
        assertEquals(40001, service.getExecutionLogs().stream().map(e -> e.targetTask()).distinct().count());
        service.reset();
        assertEquals(0, service.getTrace().size());
        assertEquals(0, service.getExecutionLogs().size());
        assertEquals(1, trace.size());
        assertEquals(1, logs.size());
    }
}

package de.ur.service;

import jakarta.annotation.PreDestroy;
import jakarta.enterprise.context.ApplicationScoped;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import java.util.*;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

@ApplicationScoped
@Slf4j
@RequiredArgsConstructor
public class TaskExecutorService {

    private final TraceService traceService;

    private final EventService eventService;

    private ScheduledExecutorService executor = Executors.newScheduledThreadPool(2);

    public void executeTask(String taskName, String constraintName, Map<String, String> payload) {
        String msgStart = String.format("Started '%s' from constraint '%s'.", taskName, constraintName);
        
        log.info(msgStart);
        traceService.logExecution("START", constraintName, taskName, msgStart, payload);

        executor.schedule(() -> {
            try {
                String msgEnd = String.format("Automatically completed task '%s'.", taskName);
                log.info(msgEnd);
                traceService.logExecution("COMPLETE", constraintName, taskName, msgEnd, payload);

                eventService.ingest(taskName, payload != null ? new HashMap<>(payload) : new HashMap<>(), true);
                log.info("Task '{}' event injected into Esper stream for constraint '{}'.", taskName, constraintName);
            } catch (RuntimeException e) {
                log.error("Task '{}' of constraint '{}' failed", taskName, constraintName, e);
            }
        }, 2, TimeUnit.SECONDS);
    }

    /**
     * Drops tasks that are scheduled but not yet completed.
     */
    public void reset() {
        executor.shutdownNow();
        executor = Executors.newScheduledThreadPool(2);
    }

    @PreDestroy
    public void cleanup() {
        executor.shutdown();
    }
}

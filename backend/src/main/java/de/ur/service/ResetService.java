package de.ur.service;

import jakarta.enterprise.context.ApplicationScoped;
import lombok.RequiredArgsConstructor;

@ApplicationScoped
@RequiredArgsConstructor
public class ResetService {
    private final EnforcementService enforcementService;
    private final TaskExecutorService taskExecutorService;
    private final EsperService esperService;
    private final ConstraintService constraintService;
    private final TraceService traceService;
    private final SignalStateService signalStateService;

    public void resetAll() {
        // Rules and pending tasks first: both still refer to the old runtime
        enforcementService.reset();
        taskExecutorService.reset();
        esperService.reset();
        constraintService.resetConstraints();
        traceService.reset();
        signalStateService.reset();
    }
}

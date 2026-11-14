package de.ur.resource;

import de.ur.dto.AllowedTaskResponse;
import de.ur.dto.FinishabilityResponse;
import de.ur.service.AnalyzerService;
import de.ur.service.ConstraintService;
import de.ur.service.TraceService;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.UriInfo;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Path("/analysis")
@Slf4j
@RequiredArgsConstructor
@Produces(MediaType.APPLICATION_JSON)
public class AnalysisResource {
    private final ConstraintService constraintService;
    private final AnalyzerService analyzer;
    private final TraceService traceService;

    @GET
    @Path("/allowed-tasks")
    public List<AllowedTaskResponse> getAllowedTasks(@Context UriInfo uriInfo) {
        Map<String, String> candidatePayload = new HashMap<>();
        uriInfo.getQueryParameters().forEach((key, values) -> candidatePayload.put(key, values.getFirst()));
        var constraints = constraintService.getConstraints().values().stream().toList();
        return analyzer.analyzeAllowedTasks(
                constraints,
                constraintService.getKnownEvents(),
                traceService.getTrace(),
                candidatePayload
        );
    }

    @GET
    @Path("/finishability")
    public FinishabilityResponse getFinishability() {
        var constraints = constraintService.getConstraints().values().stream().toList();
        return analyzer.checkFinishability(constraints);
    }
}
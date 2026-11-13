package de.ur.resource;

import de.ur.service.AnalyzerService;
import de.ur.service.ConstraintService;
import de.ur.service.TraceService;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.UriInfo;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import java.util.HashMap;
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
    public Response getAllowedTasks(@Context UriInfo uriInfo) {
        Map<String, String> candidatePayload = new HashMap<>();
        uriInfo.getQueryParameters().forEach((key, values) -> candidatePayload.put(key, values.getFirst()));
        var constraints = constraintService.getConstraints().values().stream().toList();
        var taskAnalysis = analyzer.analyzeAllowedTasks(
                constraints,
                constraintService.getKnownEvents(),
                traceService.getTrace(),
                candidatePayload
        );
        
        return Response.ok(taskAnalysis).build();
    }

    @GET
    @Path("/finishability")
    public Response getFinishability() {
        var constraints = constraintService.getConstraints().values().stream().toList();
        return Response.ok(analyzer.checkFinishability(constraints)).build();
    }
}
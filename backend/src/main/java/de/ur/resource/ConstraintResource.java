package de.ur.resource;

import de.ur.model.ConstraintType;
import de.ur.dto.ConstraintRequest;
import de.ur.dto.ConstraintResponse;
import de.ur.service.ConstraintService;
import de.ur.service.EplQueryHelper;
import jakarta.ws.rs.*;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.UriBuilder;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import java.util.List;


@Path("/constraints")
@Produces(MediaType.APPLICATION_JSON)
@Consumes(MediaType.APPLICATION_JSON)
@Slf4j
@RequiredArgsConstructor
public class ConstraintResource {
    private final ConstraintService constraintService;

    @GET
    public List<ConstraintResponse> getAllConstraints() {
        return constraintService.getConstraints().values().stream().map(ConstraintResponse::from).toList();
    }

    @POST
    @Path("/{type}")
    public Response createConstraint(@PathParam("type") ConstraintType type, ConstraintRequest request) {
        validate(request);

        log.info("Creating {} constraint: {}", type, request);
        constraintService.setupConstraint(type, request);
        return Response.created(UriBuilder.fromPath("constraints").path(request.name()).build()).build();
    }

    private static void validate(ConstraintRequest request) {
        if (request == null || request.name() == null || request.name().isBlank()) {
            throw new IllegalArgumentException("name is required");
        }
        // These values are embedded in EPL string literals
        EplQueryHelper.requireLiteralSafe(request.name(), request.activationEvent(), request.targetEvent());
    }
}

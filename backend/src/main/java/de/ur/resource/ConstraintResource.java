package de.ur.resource;

import de.ur.model.ConstraintType;
import de.ur.dto.ConstraintRequest;
import de.ur.service.ConstraintService;
import jakarta.ws.rs.*;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.UriBuilder;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;


@Path("/constraints")
@Produces(MediaType.APPLICATION_JSON)
@Consumes(MediaType.APPLICATION_JSON)
@Slf4j
@RequiredArgsConstructor
public class ConstraintResource {
    private final ConstraintService constraintService;

    @GET
    public Response getAllConstraints() {
        return Response.ok(constraintService.getConstraints().values()).build();
    }

    @POST
    @Path("/{type}")
    public Response createConstraint(@PathParam("type") String type, ConstraintRequest request) {
        ConstraintType constraintType = parseConstraintType(type);
        validate(request);

        log.info("Creating {} constraint: {}", type, request);
        constraintService.setupConstraint(constraintType, request);
        return Response.created(UriBuilder.fromPath("constraints").path(request.name()).build()).build();
    }

    private static void validate(ConstraintRequest request) {
        if (request == null || request.name() == null || request.name().isBlank()) {
            throw new IllegalArgumentException("name is required");
        }
        // These values are embedded in EPL string literals
        for (String value : new String[]{request.name(), request.activationEvent(), request.targetEvent()}) {
            if (value != null && value.matches("(?s).*['\\\\\\p{Cntrl}].*")) {
                throw new IllegalArgumentException("name and event names must not contain quotes, backslashes or control characters");
            }
        }
    }

    private static ConstraintType parseConstraintType(String type) {
        return switch (type.toLowerCase()) {
            case "existence" -> ConstraintType.EXISTENCE;
            case "notexistence" -> ConstraintType.NOT_EXISTENCE;
            case "response" -> ConstraintType.RESPONSE;
            case "respondedexistence" -> ConstraintType.RESPONDED_EXISTENCE;
            case "alternateresponse" -> ConstraintType.ALTERNATE_RESPONSE;
            case "chainresponse" -> ConstraintType.CHAIN_RESPONSE;
            case "precedence" -> ConstraintType.PRECEDENCE;
            case "alternateprecedence" -> ConstraintType.ALTERNATE_PRECEDENCE;
            case "chainprecedence" -> ConstraintType.CHAIN_PRECEDENCE;
            case "notresponse" -> ConstraintType.NOT_RESPONSE;
            case "notprecedence" -> ConstraintType.NOT_PRECEDENCE;
            default -> throw new IllegalArgumentException("Unknown constraint type: " + type);
        };
    }
}

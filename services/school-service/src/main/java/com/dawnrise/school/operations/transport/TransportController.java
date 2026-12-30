package com.dawnrise.school.operations.transport;

import com.dawnrise.school.operations.common.OperationsActor;
import com.dawnrise.school.operations.transport.TransportDtos.*;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1/transport")
@PreAuthorize("@schoolTenantSecurity.hasOrganization(authentication)")
public class TransportController {
    private final TransportService service;

    public TransportController(TransportService service) {
        this.service = service;
    }

    @GetMapping("/overview")
    @PreAuthorize("hasAuthority('TRANSPORT_VIEW')")
    public Overview overview(@AuthenticationPrincipal Jwt jwt) {
        return service.overview(actor(jwt).organizationId());
    }

    @GetMapping("/vehicles")
    @PreAuthorize("hasAuthority('TRANSPORT_VIEW')")
    public List<VehicleView> vehicles(@AuthenticationPrincipal Jwt jwt) {
        return service.vehicles(actor(jwt).organizationId());
    }

    @PostMapping("/vehicles")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('TRANSPORT_MANAGE')")
    public List<VehicleView> createVehicle(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody VehicleInput input) {
        return service.saveVehicle(actor(jwt), null, input);
    }

    @PutMapping("/vehicles/{id}")
    @PreAuthorize("hasAuthority('TRANSPORT_MANAGE')")
    public List<VehicleView> updateVehicle(@AuthenticationPrincipal Jwt jwt,
            @PathVariable long id, @Valid @RequestBody VehicleInput input) {
        return service.saveVehicle(actor(jwt), id, input);
    }

    @GetMapping("/routes")
    @PreAuthorize("hasAuthority('TRANSPORT_VIEW')")
    public List<RouteView> routes(@AuthenticationPrincipal Jwt jwt) {
        return service.routes(actor(jwt).organizationId());
    }

    @PostMapping("/routes")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('TRANSPORT_MANAGE')")
    public List<RouteView> createRoute(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody RouteInput input) {
        return service.saveRoute(actor(jwt), null, input);
    }

    @PutMapping("/routes/{id}")
    @PreAuthorize("hasAuthority('TRANSPORT_MANAGE')")
    public List<RouteView> updateRoute(@AuthenticationPrincipal Jwt jwt,
            @PathVariable long id, @Valid @RequestBody RouteInput input) {
        return service.saveRoute(actor(jwt), id, input);
    }

    @PutMapping("/routes/{id}/trip")
    @PreAuthorize("hasAuthority('TRANSPORT_MANAGE')")
    public Overview saveTrip(@AuthenticationPrincipal Jwt jwt,
            @PathVariable long id, @Valid @RequestBody TripInput input) {
        return service.saveTrip(actor(jwt), id, input);
    }

    @GetMapping("/assignments")
    @PreAuthorize("hasAuthority('TRANSPORT_VIEW')")
    public List<AssignmentView> assignments(@AuthenticationPrincipal Jwt jwt) {
        return service.assignments(actor(jwt).organizationId());
    }

    @PostMapping("/assignments")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('TRANSPORT_MANAGE')")
    public List<AssignmentView> assign(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody AssignmentInput input) {
        return service.assign(actor(jwt), input);
    }

    @PostMapping("/assignments/{id}/end")
    @PreAuthorize("hasAuthority('TRANSPORT_MANAGE')")
    public List<AssignmentView> endAssignment(@AuthenticationPrincipal Jwt jwt, @PathVariable long id) {
        return service.endAssignment(actor(jwt), id);
    }

    @GetMapping("/students/{id}")
    @PreAuthorize("hasAuthority('TRANSPORT_VIEW_SELF')")
    public List<StudentTransport> studentTransport(@AuthenticationPrincipal Jwt jwt, @PathVariable long id) {
        return service.studentTransport(actor(jwt), id);
    }

    private static OperationsActor actor(Jwt jwt) {
        return OperationsActor.from(jwt);
    }
}

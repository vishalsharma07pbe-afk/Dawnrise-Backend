package com.dawnrise.school.operations.hostel;

import com.dawnrise.school.operations.common.OperationsActor;
import com.dawnrise.school.operations.hostel.HostelDtos.*;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1/hostel")
@PreAuthorize("@schoolTenantSecurity.hasOrganization(authentication)")
public class HostelController {
    private final HostelService service;

    public HostelController(HostelService service) {
        this.service = service;
    }

    @GetMapping("/overview")
    @PreAuthorize("hasAuthority('HOSTEL_VIEW')")
    public Overview overview(@AuthenticationPrincipal Jwt jwt) {
        return service.overview(actor(jwt).organizationId());
    }

    @GetMapping("/blocks")
    @PreAuthorize("hasAuthority('HOSTEL_VIEW')")
    public List<BlockView> blocks(@AuthenticationPrincipal Jwt jwt) {
        return service.blocks(actor(jwt).organizationId());
    }

    @PostMapping("/blocks")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('HOSTEL_MANAGE')")
    public List<BlockView> createBlock(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody BlockInput input) {
        return service.saveBlock(actor(jwt), null, input);
    }

    @PutMapping("/blocks/{id}")
    @PreAuthorize("hasAuthority('HOSTEL_MANAGE')")
    public List<BlockView> updateBlock(@AuthenticationPrincipal Jwt jwt,
            @PathVariable long id, @Valid @RequestBody BlockInput input) {
        return service.saveBlock(actor(jwt), id, input);
    }

    @PostMapping("/rooms")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('HOSTEL_MANAGE')")
    public List<BlockView> createRoom(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody RoomInput input) {
        return service.saveRoom(actor(jwt), null, input);
    }

    @PutMapping("/rooms/{id}")
    @PreAuthorize("hasAuthority('HOSTEL_MANAGE')")
    public List<BlockView> updateRoom(@AuthenticationPrincipal Jwt jwt,
            @PathVariable long id, @Valid @RequestBody RoomInput input) {
        return service.saveRoom(actor(jwt), id, input);
    }

    @GetMapping("/residents")
    @PreAuthorize("hasAuthority('HOSTEL_VIEW')")
    public List<ResidentView> residents(@AuthenticationPrincipal Jwt jwt) {
        return service.residents(actor(jwt).organizationId());
    }

    @PostMapping("/residents")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('HOSTEL_MANAGE')")
    public List<ResidentView> allocate(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody AllocationInput input) {
        return service.allocate(actor(jwt), input);
    }

    @PostMapping("/residents/{id}/vacate")
    @PreAuthorize("hasAuthority('HOSTEL_MANAGE')")
    public List<ResidentView> vacate(@AuthenticationPrincipal Jwt jwt, @PathVariable long id) {
        return service.vacate(actor(jwt), id);
    }

    @GetMapping("/outings")
    @PreAuthorize("hasAuthority('HOSTEL_VIEW')")
    public List<OutingView> outings(@AuthenticationPrincipal Jwt jwt) {
        return service.outings(actor(jwt).organizationId());
    }

    @PostMapping("/outings")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('HOSTEL_MANAGE')")
    public List<OutingView> startOuting(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody OutingInput input) {
        return service.startOuting(actor(jwt), input);
    }

    @PostMapping("/outings/{id}/return")
    @PreAuthorize("hasAuthority('HOSTEL_MANAGE')")
    public List<OutingView> endOuting(@AuthenticationPrincipal Jwt jwt, @PathVariable long id) {
        return service.endOuting(actor(jwt), id);
    }

    @GetMapping("/students/{id}")
    @PreAuthorize("hasAuthority('HOSTEL_VIEW_SELF')")
    public List<StudentHostel> studentHostel(@AuthenticationPrincipal Jwt jwt, @PathVariable long id) {
        return service.studentHostel(actor(jwt), id);
    }

    private static OperationsActor actor(Jwt jwt) {
        return OperationsActor.from(jwt);
    }
}

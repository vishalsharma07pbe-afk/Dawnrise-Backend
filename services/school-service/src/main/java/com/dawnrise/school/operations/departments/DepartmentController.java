package com.dawnrise.school.operations.departments;

import com.dawnrise.school.operations.common.OperationsActor;
import com.dawnrise.school.operations.departments.DepartmentDtos.*;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;

/** The service checks which departments the signed-in person runs. */
@RestController
@RequestMapping("/api/v1/departments")
@PreAuthorize("@schoolTenantSecurity.hasOrganization(authentication) and hasAuthority('DEPARTMENT_REQUEST_CREATE')")
public class DepartmentController {
    private final DepartmentService service;

    public DepartmentController(DepartmentService service) {
        this.service = service;
    }

    @GetMapping("/{department}/overview")
    public Overview overview(@AuthenticationPrincipal Jwt jwt, @PathVariable Department department) {
        return service.overview(OperationsActor.from(jwt), department);
    }

    @GetMapping("/{department}/requests")
    public List<RequestView> requests(@AuthenticationPrincipal Jwt jwt, @PathVariable Department department,
                                      @RequestParam(defaultValue = "false") boolean closed) {
        return service.requests(OperationsActor.from(jwt), department, closed);
    }

    @GetMapping("/requests/mine")
    public List<RequestView> mine(@AuthenticationPrincipal Jwt jwt) {
        return service.mine(OperationsActor.from(jwt));
    }

    @PostMapping("/{department}/requests")
    @ResponseStatus(HttpStatus.CREATED)
    public RequestView raise(@AuthenticationPrincipal Jwt jwt, @PathVariable Department department,
                             @Valid @RequestBody RequestInput input) {
        return service.raise(OperationsActor.from(jwt), department, input);
    }

    @PostMapping("/requests/{id}/progress")
    public RequestView progress(@AuthenticationPrincipal Jwt jwt, @PathVariable long id,
                                @Valid @RequestBody ProgressInput input) {
        return service.progress(OperationsActor.from(jwt), id, input);
    }

    @GetMapping("/{department}/sessions")
    public List<SessionView> sessions(@AuthenticationPrincipal Jwt jwt, @PathVariable Department department,
                                      @RequestParam LocalDate from, @RequestParam LocalDate to) {
        return service.sessions(OperationsActor.from(jwt), department, from, to);
    }

    @PostMapping("/{department}/sessions")
    @ResponseStatus(HttpStatus.CREATED)
    public SessionView plan(@AuthenticationPrincipal Jwt jwt, @PathVariable Department department,
                            @Valid @RequestBody SessionInput input) {
        return service.saveSession(OperationsActor.from(jwt), department, null, input);
    }

    @PutMapping("/{department}/sessions/{id}")
    public SessionView change(@AuthenticationPrincipal Jwt jwt, @PathVariable Department department, @PathVariable long id,
                              @Valid @RequestBody SessionInput input) {
        return service.saveSession(OperationsActor.from(jwt), department, id, input);
    }

    @PostMapping("/{department}/sessions/{id}/status")
    public SessionView finish(@AuthenticationPrincipal Jwt jwt, @PathVariable Department department, @PathVariable long id,
                              @Valid @RequestBody SessionStatusInput input) {
        return service.finishSession(OperationsActor.from(jwt), department, id, input);
    }
}

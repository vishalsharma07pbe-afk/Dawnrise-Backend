package com.dawnrise.school.operations.visitors;

import com.dawnrise.school.operations.common.OperationsActor;
import com.dawnrise.school.operations.visitors.VisitorService.*;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;

@RestController
@RequestMapping("/api/v1/visitors")
@PreAuthorize("@schoolTenantSecurity.hasOrganization(authentication)")
public class VisitorController {
    private final VisitorService service;

    public VisitorController(VisitorService service) {
        this.service = service;
    }

    @GetMapping("/overview")
    @PreAuthorize("hasAuthority('VISITOR_VIEW')")
    public Overview overview(@AuthenticationPrincipal Jwt jwt) {
        return service.overview(OperationsActor.from(jwt).organizationId());
    }

    @GetMapping
    @PreAuthorize("hasAuthority('VISITOR_VIEW')")
    public List<VisitorView> onDate(@AuthenticationPrincipal Jwt jwt, @RequestParam LocalDate date) {
        return service.onDate(OperationsActor.from(jwt).organizationId(), date);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('VISITOR_MANAGE')")
    public VisitorView signIn(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody VisitorInput input) {
        return service.signIn(OperationsActor.from(jwt), input);
    }

    @PostMapping("/{id}/sign-out")
    @PreAuthorize("hasAuthority('VISITOR_MANAGE')")
    public VisitorView signOut(@AuthenticationPrincipal Jwt jwt, @PathVariable long id) {
        return service.signOut(OperationsActor.from(jwt), id);
    }
}

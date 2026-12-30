package com.dawnrise.school.operations.admissions;

import com.dawnrise.school.common.dto.PageResponse;
import com.dawnrise.school.operations.admissions.AdmissionDtos.*;
import com.dawnrise.school.operations.common.OperationsActor;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/admissions")
@PreAuthorize("@schoolTenantSecurity.hasOrganization(authentication)")
public class AdmissionController {
    private final AdmissionService service;

    public AdmissionController(AdmissionService service) {
        this.service = service;
    }

    @GetMapping("/overview")
    @PreAuthorize("hasAuthority('ADMISSION_VIEW')")
    public Overview overview(@AuthenticationPrincipal Jwt jwt) {
        return service.overview(OperationsActor.from(jwt).organizationId());
    }

    @GetMapping("/applications")
    @PreAuthorize("hasAuthority('ADMISSION_VIEW')")
    public PageResponse<ApplicationView> applications(@AuthenticationPrincipal Jwt jwt,
                                                      @RequestParam(defaultValue = "") String status,
                                                      @RequestParam(defaultValue = "") @Size(max = 120) String query,
                                                      @RequestParam(defaultValue = "0") @Min(0) @Max(100000) int page,
                                                      @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return service.applications(OperationsActor.from(jwt).organizationId(), status, query, page, size);
    }

    @GetMapping("/applications/{id}")
    @PreAuthorize("hasAuthority('ADMISSION_VIEW')")
    public ApplicationDetail application(@AuthenticationPrincipal Jwt jwt, @PathVariable long id) {
        return service.application(OperationsActor.from(jwt).organizationId(), id);
    }

    @PostMapping("/applications")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('ADMISSION_MANAGE')")
    public ApplicationDetail create(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody ApplicationInput input) {
        return service.create(OperationsActor.from(jwt), input);
    }

    @PutMapping("/applications/{id}")
    @PreAuthorize("hasAuthority('ADMISSION_MANAGE')")
    public ApplicationDetail update(@AuthenticationPrincipal Jwt jwt, @PathVariable long id,
                                    @Valid @RequestBody ApplicationInput input) {
        return service.update(OperationsActor.from(jwt), id, input);
    }

    @PostMapping("/applications/{id}/status")
    @PreAuthorize("hasAuthority('ADMISSION_MANAGE')")
    public ApplicationDetail changeStatus(@AuthenticationPrincipal Jwt jwt, @PathVariable long id,
                                          @Valid @RequestBody StatusInput input) {
        return service.changeStatus(OperationsActor.from(jwt), id, input);
    }

    @PutMapping("/applications/{id}/student")
    @PreAuthorize("hasAuthority('ADMISSION_MANAGE')")
    public ApplicationDetail linkStudent(@AuthenticationPrincipal Jwt jwt, @PathVariable long id,
                                         @Valid @RequestBody StudentLinkInput input) {
        return service.linkStudent(OperationsActor.from(jwt), id, input);
    }
}

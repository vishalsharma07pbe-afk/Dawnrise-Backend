package com.dawnrise.school.operations.library;

import com.dawnrise.school.common.dto.PageResponse;
import com.dawnrise.school.operations.common.OperationsActor;
import com.dawnrise.school.operations.library.LibraryDtos.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1/library")
@PreAuthorize("@schoolTenantSecurity.hasOrganization(authentication)")
public class LibraryController {
    private final LibraryService service;

    public LibraryController(LibraryService service) {
        this.service = service;
    }

    @GetMapping("/overview")
    @PreAuthorize("hasAuthority('LIBRARY_VIEW')")
    public Overview overview(@AuthenticationPrincipal Jwt jwt) {
        return service.overview(actor(jwt).organizationId());
    }

    @GetMapping("/books")
    @PreAuthorize("hasAnyAuthority('LIBRARY_VIEW','LIBRARY_VIEW_SELF')")
    public PageResponse<BookView> books(@AuthenticationPrincipal Jwt jwt,
            @RequestParam(defaultValue = "") @Size(max = 120) String query,
            @RequestParam(defaultValue = "0") @Min(0) @Max(100000) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return service.books(actor(jwt).organizationId(), query, page, size);
    }

    @PostMapping("/books")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('LIBRARY_MANAGE')")
    public BookView createBook(@AuthenticationPrincipal Jwt jwt,
            @Valid @RequestBody BookInput input) {
        return service.saveBook(actor(jwt), null, input);
    }

    @PutMapping("/books/{id}")
    @PreAuthorize("hasAuthority('LIBRARY_MANAGE')")
    public BookView updateBook(@AuthenticationPrincipal Jwt jwt,
            @PathVariable long id,
            @Valid @RequestBody BookInput input) {
        return service.saveBook(actor(jwt), id, input);
    }

    @GetMapping("/loans")
    @PreAuthorize("hasAuthority('LIBRARY_VIEW')")
    public PageResponse<LoanView> loans(@AuthenticationPrincipal Jwt jwt,
            @RequestParam(defaultValue = "OPEN") String state,
            @RequestParam(defaultValue = "") @Size(max = 120) String query,
            @RequestParam(defaultValue = "0") @Min(0) @Max(100000) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return service.loans(actor(jwt).organizationId(), state, query, page, size);
    }

    @PostMapping("/loans")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('LIBRARY_MANAGE')")
    public LoanView issue(@AuthenticationPrincipal Jwt jwt,
            @Valid @RequestBody LoanInput input) {
        return service.issue(actor(jwt), input);
    }

    @PostMapping("/loans/{id}/return")
    @PreAuthorize("hasAuthority('LIBRARY_MANAGE')")
    public LoanView returnBook(@AuthenticationPrincipal Jwt jwt,
            @PathVariable long id,
            @Valid @RequestBody LoanAction input) {
        return service.returnBook(actor(jwt), id, input.expectedVersion());
    }

    @PostMapping("/loans/{id}/renew")
    @PreAuthorize("hasAuthority('LIBRARY_MANAGE')")
    public LoanView renew(@AuthenticationPrincipal Jwt jwt,
            @PathVariable long id,
            @Valid @RequestBody LoanAction input) {
        return service.renew(actor(jwt), id, input.expectedVersion());
    }

    @PostMapping("/loans/{id}/fine")
    @PreAuthorize("hasAuthority('LIBRARY_MANAGE')")
    public LoanView settleFine(@AuthenticationPrincipal Jwt jwt,
            @PathVariable long id,
            @Valid @RequestBody FineInput input) {
        return service.settleFine(actor(jwt), id, input);
    }

    @GetMapping("/settings")
    @PreAuthorize("hasAuthority('LIBRARY_VIEW')")
    public SettingsView settings(@AuthenticationPrincipal Jwt jwt) {
        return service.settings(actor(jwt).organizationId());
    }

    @PutMapping("/settings")
    @PreAuthorize("hasAuthority('LIBRARY_MANAGE')")
    public SettingsView saveSettings(@AuthenticationPrincipal Jwt jwt,
            @Valid @RequestBody SettingsInput input) {
        return service.saveSettings(actor(jwt), input);
    }

    @GetMapping("/members/{id}/loans")
    @PreAuthorize("hasAuthority('LIBRARY_VIEW_SELF')")
    public List<LoanView> memberLoans(@AuthenticationPrincipal Jwt jwt,
            @PathVariable long id) {
        return service.memberLoans(actor(jwt), id);
    }

    private static OperationsActor actor(Jwt jwt) {
        return OperationsActor.from(jwt);
    }
}

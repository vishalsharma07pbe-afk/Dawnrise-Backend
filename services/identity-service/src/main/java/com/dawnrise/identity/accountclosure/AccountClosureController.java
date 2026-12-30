package com.dawnrise.identity.accountclosure;

import com.dawnrise.identity.accountclosure.AccountClosureDtos.ClosureView;
import com.dawnrise.identity.accountclosure.AccountClosureDtos.CreateInput;
import com.dawnrise.identity.accountclosure.AccountClosureDtos.DecisionInput;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1/organizations/{organizationId}/account-closures")
public class AccountClosureController {
    private static final String TENANT = "@organizationTokenSecurity.isOrganizationUser(authentication) and "
            + "@tenantSecurity.canAccessOrganization(authentication, #organizationId) and ";

    private final AccountClosureService service;

    public AccountClosureController(AccountClosureService service) {
        this.service = service;
    }

    @GetMapping
    @PreAuthorize(TENANT + "hasAnyAuthority('USER_DEACTIVATE','PERMANENT_DELETION_APPROVE')")
    public List<ClosureView> list(@PathVariable Long organizationId, @AuthenticationPrincipal Jwt jwt) {
        return service.list(organizationId, userId(jwt));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize(TENANT + "hasAuthority('USER_DEACTIVATE')")
    public ClosureView create(@PathVariable Long organizationId, @AuthenticationPrincipal Jwt jwt,
                              @Valid @RequestBody CreateInput input) {
        return service.create(organizationId, userId(jwt), input);
    }

    @PostMapping("/{requestId}/decisions")
    @PreAuthorize(TENANT + "hasAuthority('PERMANENT_DELETION_APPROVE')")
    public ClosureView decide(@PathVariable Long organizationId, @PathVariable long requestId,
                              @AuthenticationPrincipal Jwt jwt, @Valid @RequestBody DecisionInput input) {
        return service.decide(organizationId, userId(jwt), requestId, input);
    }

    @PostMapping("/{requestId}/cancel")
    @PreAuthorize(TENANT + "hasAuthority('USER_DEACTIVATE')")
    public ClosureView cancel(@PathVariable Long organizationId, @PathVariable long requestId,
                              @AuthenticationPrincipal Jwt jwt) {
        return service.cancel(organizationId, userId(jwt), requestId);
    }

    private static long userId(Jwt jwt) {
        return Long.parseLong(jwt.getSubject());
    }
}

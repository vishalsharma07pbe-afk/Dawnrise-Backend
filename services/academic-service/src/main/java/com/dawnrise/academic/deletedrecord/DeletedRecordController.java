package com.dawnrise.academic.deletedrecord;

import com.dawnrise.academic.deletedrecord.DeletedRecordDtos.DecisionInput;
import com.dawnrise.academic.deletedrecord.DeletedRecordDtos.DeletedRecordView;
import com.dawnrise.academic.deletedrecord.DeletedRecordDtos.DeletionRequestInput;
import com.dawnrise.academic.security.AuthenticatedAcademicActor;
import com.dawnrise.academic.security.RecentAuthenticationGuard;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1/deleted-records")
public class DeletedRecordController {
    private static final String TENANT = "@academicTenantSecurity.hasOrganization(authentication) and ";

    private final DeletedRecordService service;
    private final RecentAuthenticationGuard recentAuthentication;

    public DeletedRecordController(DeletedRecordService service, RecentAuthenticationGuard recentAuthentication) {
        this.service = service;
        this.recentAuthentication = recentAuthentication;
    }

    @GetMapping
    @PreAuthorize(TENANT + "hasAuthority('DELETED_RECORD_VIEW')")
    public List<DeletedRecordView> list(JwtAuthenticationToken authentication) {
        return service.list(organization(authentication), actor(authentication), canApprove(authentication));
    }

    @PostMapping("/{recordId}/restore")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize(TENANT + "hasAuthority('DELETED_RECORD_RESTORE')")
    public void restore(@PathVariable long recordId, JwtAuthenticationToken authentication) {
        service.restore(organization(authentication), actor(authentication), recordId);
    }

    @PostMapping("/{recordId}/deletion-request")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize(TENANT + "hasAuthority('PERMANENT_DELETION_REQUEST')")
    public void request(@PathVariable long recordId, @Valid @RequestBody DeletionRequestInput input,
                        JwtAuthenticationToken authentication) {
        service.request(organization(authentication), actor(authentication), recordId, input);
    }

    @PostMapping("/{recordId}/deletion-request/cancel")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize(TENANT + "hasAuthority('PERMANENT_DELETION_REQUEST')")
    public void cancel(@PathVariable long recordId, JwtAuthenticationToken authentication) {
        service.cancel(organization(authentication), actor(authentication), recordId);
    }

    @PostMapping("/{recordId}/deletion-request/decisions")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize(TENANT + "hasAuthority('PERMANENT_DELETION_APPROVE')")
    public void decide(@PathVariable long recordId, @Valid @RequestBody DecisionInput input,
                       JwtAuthenticationToken authentication) {
        recentAuthentication.require(authentication.getToken());
        service.decide(organization(authentication), actor(authentication), recordId, input);
    }

    private static long organization(JwtAuthenticationToken authentication) {
        return AuthenticatedAcademicActor.organizationId(authentication);
    }

    private static long actor(JwtAuthenticationToken authentication) {
        return AuthenticatedAcademicActor.userId(authentication);
    }

    private static boolean canApprove(JwtAuthenticationToken authentication) {
        return authentication.getAuthorities().stream()
                .anyMatch(authority -> "PERMANENT_DELETION_APPROVE".equals(authority.getAuthority()));
    }
}

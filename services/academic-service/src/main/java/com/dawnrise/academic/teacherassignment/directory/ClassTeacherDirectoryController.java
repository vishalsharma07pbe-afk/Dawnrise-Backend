package com.dawnrise.academic.teacherassignment.directory;

import com.dawnrise.academic.teacherassignment.directory.ClassTeacherDirectory.ClassTeacher;
import jakarta.validation.constraints.Positive;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** Who the class teacher is and who teaches a subject: names only, for the voice helper and simple look-ups. */
@RestController
@RequestMapping("/api/v1/class-teachers")
@Validated
public class ClassTeacherDirectoryController {
    private final ClassTeacherDirectory directory;

    public ClassTeacherDirectoryController(ClassTeacherDirectory directory) {
        this.directory = directory;
    }

    /** Staff see every class, a student their own, a parent the class of the child they name. */
    @GetMapping
    @PreAuthorize("@academicTenantSecurity.hasOrganization(authentication)")
    public List<ClassTeacher> list(JwtAuthenticationToken authentication,
                                   @RequestParam(required = false) @Positive Long studentUserId) {
        Number organization = authentication.getToken().getClaim("organizationId");
        List<String> roles = authentication.getToken().getClaimAsStringList("roles");
        return directory.visibleTo(organization.longValue(), Long.parseLong(authentication.getName()),
                roles == null ? List.of() : roles, studentUserId);
    }
}

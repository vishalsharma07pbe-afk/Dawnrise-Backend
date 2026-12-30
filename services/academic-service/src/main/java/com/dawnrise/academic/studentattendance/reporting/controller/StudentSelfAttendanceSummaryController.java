package com.dawnrise.academic.studentattendance.reporting.controller;

import com.dawnrise.academic.security.AuthenticatedAcademicActor;
import com.dawnrise.academic.studentattendance.reporting.dto.GuardianAttendanceSummaryResponse;
import com.dawnrise.academic.studentattendance.reporting.service.GuardianAttendanceSummaryService;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/student-attendance/self")
public class StudentSelfAttendanceSummaryController {
    private final GuardianAttendanceSummaryService service;

    public StudentSelfAttendanceSummaryController(GuardianAttendanceSummaryService service) {
        this.service = service;
    }

    @GetMapping("/summary")
    @PreAuthorize("@academicTenantSecurity.hasOrganization(authentication) and hasAuthority('STUDENT_ATTENDANCE_VIEW_SELF')")
    public GuardianAttendanceSummaryResponse summary(JwtAuthenticationToken authentication) {
        return service.self(AuthenticatedAcademicActor.organizationId(authentication),
                AuthenticatedAcademicActor.userId(authentication));
    }
}

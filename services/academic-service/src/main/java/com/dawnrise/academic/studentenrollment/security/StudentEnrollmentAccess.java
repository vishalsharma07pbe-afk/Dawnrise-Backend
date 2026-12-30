package com.dawnrise.academic.studentenrollment.security;

import com.dawnrise.academic.security.AuthenticatedAcademicActor;
import com.dawnrise.academic.studentattendance.security.StudentAttendanceAccessRoles;
import com.dawnrise.academic.studentenrollment.dto.StudentEnrollmentResponse;
import com.dawnrise.academic.teacherassignment.repository.TeacherAssignmentRepository;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Set;

/** Teachers see only the classes they teach. The offices listed here work with the whole school. */
@Component
public class StudentEnrollmentAccess {

    private static final Set<String> SCHOOL_WIDE_AUTHORITIES = Set.of(
            "ROLE_ADMIN", "ROLE_PRINCIPAL", "ROLE_VICE_PRINCIPAL", "ROLE_GOVERNING_AUTHORITY",
            "ROLE_ADMISSIONS_OFFICER", "ROLE_EXAMINATION_CONTROLLER");

    private final TeacherAssignmentRepository teacherAssignments;

    public StudentEnrollmentAccess(TeacherAssignmentRepository teacherAssignments) {
        this.teacherAssignments = teacherAssignments;
    }

    public void requireSection(JwtAuthenticationToken authentication, long academicYearId,
                               long gradeLevelId, long sectionId) {
        if (!isSchoolWide(authentication) && !teaches(authentication, academicYearId, gradeLevelId, sectionId)) {
            throw new AccessDeniedException("Access Denied");
        }
    }

    /** A teacher may see a student's history once the student has been in one of their classes. */
    public void requireAnySection(JwtAuthenticationToken authentication, List<StudentEnrollmentResponse> enrollments) {
        if (!isSchoolWide(authentication) && enrollments.stream().noneMatch(enrollment -> teaches(
                authentication, enrollment.academicYearId(), enrollment.gradeLevelId(), enrollment.sectionId()))) {
            throw new AccessDeniedException("Access Denied");
        }
    }

    private boolean teaches(JwtAuthenticationToken authentication, long academicYearId,
                            long gradeLevelId, long sectionId) {
        return teacherAssignments
                .existsByOrganizationIdAndAcademicYearIdAndGradeLevelIdAndSectionIdAndTeacherUserId(
                        AuthenticatedAcademicActor.organizationId(authentication), academicYearId,
                        gradeLevelId, sectionId, AuthenticatedAcademicActor.userId(authentication));
    }

    private static boolean isSchoolWide(JwtAuthenticationToken authentication) {
        return StudentAttendanceAccessRoles.authorityNames(authentication.getAuthorities()).stream()
                .anyMatch(SCHOOL_WIDE_AUTHORITIES::contains);
    }
}

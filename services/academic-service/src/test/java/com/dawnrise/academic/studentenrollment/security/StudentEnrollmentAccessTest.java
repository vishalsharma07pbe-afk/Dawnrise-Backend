package com.dawnrise.academic.studentenrollment.security;

import com.dawnrise.academic.teacherassignment.repository.TeacherAssignmentRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class StudentEnrollmentAccessTest {
    private final TeacherAssignmentRepository assignments = mock(TeacherAssignmentRepository.class);
    private final StudentEnrollmentAccess access = new StudentEnrollmentAccess(assignments);

    @Test
    void teacherOpensOnlyTheirOwnSections() {
        when(assignments.existsByOrganizationIdAndAcademicYearIdAndGradeLevelIdAndSectionIdAndTeacherUserId(
                7L, 1L, 2L, 3L, 42L)).thenReturn(true);
        assertDoesNotThrow(() -> access.requireSection(user("ROLE_TEACHER"), 1, 2, 3));
        assertThrows(AccessDeniedException.class, () -> access.requireSection(user("ROLE_TEACHER"), 1, 2, 4));
        assertThrows(AccessDeniedException.class, () -> access.requireAnySection(user("ROLE_TEACHER"), List.of()));
    }

    @ParameterizedTest
    @ValueSource(strings = {"ROLE_ADMIN", "ROLE_PRINCIPAL", "ROLE_VICE_PRINCIPAL", "ROLE_ADMISSIONS_OFFICER",
            "ROLE_EXAMINATION_CONTROLLER", "ROLE_GOVERNING_AUTHORITY"})
    void schoolOfficesOpenEverySection(String role) {
        assertDoesNotThrow(() -> access.requireSection(user(role), 1, 2, 4));
    }

    private static JwtAuthenticationToken user(String role) {
        Jwt jwt = Jwt.withTokenValue("token").header("alg", "none").subject("42").claim("organizationId", 7L).build();
        return new JwtAuthenticationToken(jwt, List.of(new SimpleGrantedAuthority(role)));
    }
}

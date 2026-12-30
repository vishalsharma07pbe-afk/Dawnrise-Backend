package com.dawnrise.academic.teacherassignment.directory;

import com.dawnrise.academic.results.integration.identity.IdentityGuardianAccessClient;
import com.dawnrise.academic.teacherassignment.integration.identity.IdentityTeacherEligibilityClient;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.AccessDeniedException;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** Who may ask about which class. What the query returns is checked against the demo schools. */
class ClassTeacherDirectoryTest {
    private final JdbcClient jdbc = mock(JdbcClient.class);
    private final IdentityGuardianAccessClient guardians = mock(IdentityGuardianAccessClient.class);
    private final ClassTeacherDirectory directory =
            new ClassTeacherDirectory(jdbc, mock(IdentityTeacherEligibilityClient.class), guardians);

    @Test
    void familiesCannotAskAboutOtherClasses() {
        when(guardians.hasActiveRelationship(7, 50, 100)).thenReturn(true);
        assertThrows(AccessDeniedException.class, () -> directory.visibleTo(7, 100, List.of("STUDENT"), 101L));
        assertThrows(AccessDeniedException.class, () -> directory.visibleTo(7, 50, List.of("PARENT"), 101L));
        assertThrows(AccessDeniedException.class, () -> directory.visibleTo(7, 50, List.of("PARENT"), null));
        assertThrows(AccessDeniedException.class, () -> directory.visibleTo(7, 50, List.of(), null));
        verifyNoInteractions(jdbc);
    }
}

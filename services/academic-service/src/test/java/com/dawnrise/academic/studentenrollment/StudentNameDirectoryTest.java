package com.dawnrise.academic.studentenrollment;

import com.dawnrise.academic.studentenrollment.integration.identity.*;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.stream.LongStream;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class StudentNameDirectoryTest {
    private final IdentityStudentEligibilityClient client = mock(IdentityStudentEligibilityClient.class);
    private final StudentNameDirectory directory = new StudentNameDirectory(client);

    @Test
    void asksInBatchesOfOneHundred() {
        directory.names(7, LongStream.rangeClosed(1, 230).boxed().toList());
        verify(client, times(3)).checkBatch(eq(7L), argThat(ids -> ids.size() <= 100));
    }

    @Test
    void returnsNoNamesWhenIdentityFails() {
        when(client.checkBatch(anyLong(), anyList())).thenThrow(new IllegalStateException("down"));
        assertEquals(Map.of(), directory.names(7, List.of(1L)));
    }

    @Test
    void ignoresNamesFromAnotherSchool() {
        var response = new BatchStudentEnrollmentEligibilityResponse(List.of(
                new StudentEnrollmentEligibilityResponse(1L, 7L, " Asha Rao ", true, null),
                new StudentEnrollmentEligibilityResponse(2L, 8L, "Someone Else", true, null)));
        when(client.checkBatch(7, List.of(1L, 2L))).thenReturn(response);
        assertEquals(Map.of(1L, "Asha Rao"), directory.names(7, List.of(1L, 2L)));
    }
}

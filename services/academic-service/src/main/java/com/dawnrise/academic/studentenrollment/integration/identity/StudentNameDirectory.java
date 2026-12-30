package com.dawnrise.academic.studentenrollment.integration.identity;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Resolves student display names for responses the caller is already allowed to read.
 * Names are a convenience: when identity-service cannot answer, the result is empty and the
 * response is returned without them.
 */
@Component
public class StudentNameDirectory {

    private static final Logger log = LoggerFactory.getLogger(StudentNameDirectory.class);
    private static final int IDENTITY_BATCH_LIMIT = 100;

    private final IdentityStudentEligibilityClient identityStudents;

    public StudentNameDirectory(IdentityStudentEligibilityClient identityStudents) {
        this.identityStudents = identityStudents;
    }

    public Map<Long, String> names(long organizationId, Collection<Long> studentUserIds) {
        List<Long> ids = studentUserIds.stream().filter(Objects::nonNull).distinct().sorted().toList();
        Map<Long, String> names = new HashMap<>();
        for (int start = 0; start < ids.size(); start += IDENTITY_BATCH_LIMIT) {
            List<Long> batch = ids.subList(start, Math.min(start + IDENTITY_BATCH_LIMIT, ids.size()));
            try {
                BatchStudentEnrollmentEligibilityResponse response =
                        identityStudents.checkBatch(organizationId, batch);
                if (response == null || response.results() == null) continue;
                response.results().stream()
                        .filter(Objects::nonNull)
                        .filter(item -> Objects.equals(item.organizationId(), organizationId))
                        .filter(item -> batch.contains(item.userId()))
                        .filter(item -> item.displayName() != null && !item.displayName().isBlank())
                        .forEach(item -> names.put(item.userId(), item.displayName().trim()));
            } catch (RuntimeException exception) {
                log.warn("Student names could not be resolved for organization {}", organizationId, exception);
                return Map.copyOf(names);
            }
        }
        return Map.copyOf(names);
    }
}

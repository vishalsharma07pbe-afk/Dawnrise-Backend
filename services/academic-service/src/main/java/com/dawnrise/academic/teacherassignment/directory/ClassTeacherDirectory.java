package com.dawnrise.academic.teacherassignment.directory;

import com.dawnrise.academic.results.integration.identity.IdentityGuardianAccessClient;
import com.dawnrise.academic.teacherassignment.integration.identity.IdentityTeacherEligibilityClient;
import com.dawnrise.academic.teacherassignment.integration.identity.TeachingEligibilityResponse;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

@Service
public class ClassTeacherDirectory {
    private static final Set<String> FAMILY = Set.of("STUDENT", "PARENT");
    private static final int IDENTITY_BATCH_LIMIT = 100;

    private final JdbcClient jdbc;
    private final IdentityTeacherEligibilityClient teachers;
    private final IdentityGuardianAccessClient guardians;

    public ClassTeacherDirectory(JdbcClient jdbc, IdentityTeacherEligibilityClient teachers,
                                 IdentityGuardianAccessClient guardians) {
        this.jdbc = jdbc;
        this.teachers = teachers;
        this.guardians = guardians;
    }

    /** @param subjectName null for the class teacher */
    public record ClassTeacher(String gradeName, String sectionName, String subjectName, String teacherName) {
    }

    private record Row(String grade, String section, String subject, long teacher) {
    }

    public List<ClassTeacher> visibleTo(long organizationId, long userId, List<String> roles, Long studentUserId) {
        boolean staff = roles.stream().anyMatch(role -> !FAMILY.contains(role));
        if (staff) {
            return find(organizationId, null);
        }
        if (roles.contains("STUDENT") && (studentUserId == null || studentUserId == userId)) {
            return find(organizationId, userId);
        }
        if (roles.contains("PARENT") && studentUserId != null
                && guardians.hasActiveRelationship(organizationId, userId, studentUserId)) {
            return find(organizationId, studentUserId);
        }
        throw new AccessDeniedException("These classes are not open to this person");
    }

    private List<ClassTeacher> find(long organizationId, Long student) {
        String own = student == null ? "" : """
                 AND EXISTS (SELECT 1 FROM student_enrollments e WHERE e.organization_id=ta.organization_id
                   AND e.academic_year_id=ta.academic_year_id AND e.section_id=ta.section_id
                   AND e.student_user_id=:student AND e.status='ENROLLED')
                """;
        var query = jdbc.sql("""
                SELECT g.name grade_name,s.name section_name,sub.name subject_name,ta.teacher_user_id
                FROM teacher_assignments ta
                JOIN academic_years y ON y.id=ta.academic_year_id AND y.organization_id=ta.organization_id AND y.status='ACTIVE'
                JOIN sections s ON s.id=ta.section_id AND s.organization_id=ta.organization_id
                JOIN grade_levels g ON g.id=ta.grade_level_id AND g.organization_id=ta.organization_id
                LEFT JOIN grade_level_subjects gs ON gs.id=ta.grade_level_subject_id AND gs.organization_id=ta.organization_id
                LEFT JOIN subjects sub ON sub.id=gs.subject_id AND sub.organization_id=ta.organization_id
                WHERE ta.organization_id=:org""" + own + """
                 ORDER BY g.display_order,s.name,gs.display_order NULLS FIRST
                """).param("org", organizationId);
        if (student != null) {
            query = query.param("student", student);
        }
        List<Row> rows = query.query((result, index) -> new Row(result.getString("grade_name"),
                result.getString("section_name"), result.getString("subject_name"), result.getLong("teacher_user_id"))).list();
        Map<Long, String> names = names(organizationId, rows.stream().map(Row::teacher).distinct().sorted().toList());
        return rows.stream().filter(row -> names.containsKey(row.teacher()))
                .map(row -> new ClassTeacher(row.grade(), row.section(), row.subject(), names.get(row.teacher()))).toList();
    }

    private Map<Long, String> names(long organizationId, List<Long> ids) {
        Map<Long, String> names = new HashMap<>();
        for (int start = 0; start < ids.size(); start += IDENTITY_BATCH_LIMIT) {
            var answer = teachers.checkBatch(organizationId, ids.subList(start, Math.min(start + IDENTITY_BATCH_LIMIT, ids.size())));
            if (answer == null || answer.results() == null) {
                continue;
            }
            answer.results().stream().filter(Objects::nonNull)
                    .filter(one -> Objects.equals(one.organizationId(), organizationId))
                    .filter(TeachingEligibilityResponse::eligible)
                    .filter(one -> one.displayName() != null && !one.displayName().isBlank())
                    .forEach(one -> names.put(one.userId(), one.displayName().trim()));
        }
        return names;
    }
}

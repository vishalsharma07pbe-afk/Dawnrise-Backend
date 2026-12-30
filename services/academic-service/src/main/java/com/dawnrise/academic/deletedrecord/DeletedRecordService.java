package com.dawnrise.academic.deletedrecord;

import com.dawnrise.academic.deletedrecord.DeletedRecordDtos.Decision;
import com.dawnrise.academic.deletedrecord.DeletedRecordDtos.DecisionInput;
import com.dawnrise.academic.deletedrecord.DeletedRecordDtos.DecisionView;
import com.dawnrise.academic.deletedrecord.DeletedRecordDtos.DeletedRecordView;
import com.dawnrise.academic.deletedrecord.DeletedRecordDtos.DeletionRequestInput;
import com.dawnrise.academic.deletedrecord.DeletedRecordDtos.DeletionRequestView;
import com.dawnrise.academic.teacherassignment.integration.identity.IdentityTeacherEligibilityClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.OffsetDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Removed records can be put back by a senior person. Erasing one for good needs a
 * request and two other approvers.
 */
@Service
@Transactional
public class DeletedRecordService {
    static final int APPROVALS_REQUIRED = 2;

    /** Must match the tables given a keep_deleted_record trigger. Names from here go into SQL. */
    private static final Set<String> RESTORABLE_TABLES = Set.of(
            "teacher_assignments", "grade_level_subjects", "timetable_section_subject_requirements",
            "timetable_subject_room_requirements", "timetable_alternate_teacher_eligibilities",
            "grading_policies", "grading_policy_bands", "scheduled_assessments", "timetable_teacher_availability",
            "learning_tasks", "learning_attachments", "learning_student_progress");

    private static final Logger log = LoggerFactory.getLogger(DeletedRecordService.class);
    private static final int IDENTITY_BATCH_LIMIT = 100;

    private final JdbcClient db;
    private final IdentityTeacherEligibilityClient identityUsers;

    public DeletedRecordService(JdbcClient db, IdentityTeacherEligibilityClient identityUsers) {
        this.db = db;
        this.identityUsers = identityUsers;
    }

    @Transactional(readOnly = true)
    public List<DeletedRecordView> list(long organizationId, long viewerId, boolean approver) {
        List<Row> rows = db.sql("""
                SELECT r.id,r.record_type,r.deleted_by_user_id,r.deleted_at,
                  CASE r.record_type
                    WHEN 'teacher_assignments' THEN CASE WHEN d.row_data->>'assignment_type'='CLASS_TEACHER'
                      THEN 'Class teacher' ELSE COALESCE(subject.name||' teacher','Subject teacher') END
                    WHEN 'scheduled_assessments' THEN COALESCE(subject.name||' exam','Exam paper')
                    WHEN 'grading_policies' THEN d.row_data->>'name'
                    WHEN 'learning_tasks' THEN LEFT(d.row_data->>'description',120)
                    WHEN 'grade_level_subjects' THEN COALESCE(subject.name,'Class subject')
                    WHEN 'timetable_teacher_availability' THEN 'Teacher availability'
                    ELSE 'Other record' END title,
                  CONCAT_WS(' · ',grade.name||COALESCE(' '||section.name,''),exam.name,post.title,year.name) detail,
                  (d.row_data->>'teacher_user_id')::BIGINT person_user_id,
                  q.id request_id,q.reason,q.requested_by_user_id,q.created_at request_created_at
                FROM deleted_records r
                JOIN LATERAL (SELECT row_data FROM deleted_record_rows WHERE deleted_record_id=r.id
                  ORDER BY id LIMIT 1) d ON TRUE
                LEFT JOIN permanent_deletion_requests q ON q.deleted_record_id=r.id AND q.status='PENDING'
                LEFT JOIN learning_posts post ON post.organization_id=r.organization_id
                  AND post.id=(d.row_data->>'post_id')::BIGINT
                LEFT JOIN grade_levels grade ON grade.organization_id=r.organization_id
                  AND grade.id=COALESCE((d.row_data->>'grade_level_id')::BIGINT,post.grade_level_id)
                LEFT JOIN sections section ON section.organization_id=r.organization_id
                  AND section.id=COALESCE((d.row_data->>'section_id')::BIGINT,post.section_id)
                LEFT JOIN academic_years year ON year.organization_id=r.organization_id
                  AND year.id=COALESCE((d.row_data->>'academic_year_id')::BIGINT,post.academic_year_id)
                LEFT JOIN examinations exam ON exam.organization_id=r.organization_id
                  AND exam.id=(d.row_data->>'examination_id')::BIGINT
                LEFT JOIN grade_level_subjects taught ON taught.organization_id=r.organization_id
                  AND taught.id=(d.row_data->>'grade_level_subject_id')::BIGINT
                LEFT JOIN subjects subject ON subject.organization_id=r.organization_id
                  AND subject.id=COALESCE((d.row_data->>'subject_id')::BIGINT,taught.subject_id)
                WHERE r.organization_id=:org AND r.status='REMOVED'
                ORDER BY (q.id IS NOT NULL) DESC,r.id DESC LIMIT 200
                """).param("org", organizationId).query(Row.class).list();
        Map<Long, List<DecisionRow>> decisions = db.sql("""
                SELECT d.request_id,d.approver_user_id,d.decision,d.comment,d.decided_at
                FROM permanent_deletion_decisions d JOIN permanent_deletion_requests q ON q.id=d.request_id
                WHERE d.organization_id=:org AND q.status='PENDING' ORDER BY d.decided_at
                """).param("org", organizationId).query(DecisionRow.class).list().stream()
                .collect(Collectors.groupingBy(DecisionRow::requestId));
        Map<Long, String> names = names(organizationId, Stream.concat(
                rows.stream().flatMap(row -> Stream.of(row.personUserId(), row.deletedByUserId(), row.requestedByUserId())),
                decisions.values().stream().flatMap(List::stream).map(DecisionRow::approverUserId)));
        return rows.stream().map(row -> new DeletedRecordView(row.id(), row.recordType(), row.title(), row.detail(),
                names.get(row.personUserId()), names.get(row.deletedByUserId()), row.deletedAt(),
                requestView(row, decisions, names, viewerId, approver))).toList();
    }

    /** The list stays usable without names when identity-service cannot answer. */
    private Map<Long, String> names(long organizationId, Stream<Long> userIds) {
        List<Long> ids = userIds.filter(Objects::nonNull).distinct().sorted().toList();
        Map<Long, String> names = new HashMap<>();
        try {
            for (int start = 0; start < ids.size(); start += IDENTITY_BATCH_LIMIT) {
                identityUsers.checkBatch(organizationId, ids.subList(start, Math.min(start + IDENTITY_BATCH_LIMIT, ids.size())))
                        .results().stream()
                        .filter(user -> Objects.equals(user.organizationId(), organizationId) && user.displayName() != null)
                        .forEach(user -> names.put(user.userId(), user.displayName()));
            }
        } catch (RuntimeException exception) {
            log.warn("Names could not be resolved for organization {}", organizationId, exception);
        }
        return names;
    }

    public void restore(long organizationId, long actorId, long recordId) {
        lock(organizationId, recordId);
        if (pendingRequest(organizationId, recordId, false) != null) {
            throw conflict("Permanent deletion of this record is waiting for approval. Reject or cancel that first");
        }
        List<KeptRow> rows = db.sql("""
                SELECT id,table_name FROM deleted_record_rows
                WHERE organization_id=:org AND deleted_record_id=:id ORDER BY id
                """).param("org", organizationId).param("id", recordId).query(KeptRow.class).list();
        requireStillEditable(organizationId, recordId);
        try {
            rows.forEach(row -> putBack(organizationId, row));
        } catch (DataIntegrityViolationException exception) {
            throw conflict("This cannot be put back because something has replaced it or a record it needs is gone");
        }
        resolve(organizationId, actorId, recordId, "RESTORED");
    }

    public void request(long organizationId, long actorId, long recordId, DeletionRequestInput input) {
        lock(organizationId, recordId);
        int added = db.sql("""
                INSERT INTO permanent_deletion_requests(organization_id,deleted_record_id,reason,requested_by_user_id)
                VALUES(:org,:id,:reason,:actor) ON CONFLICT DO NOTHING
                """).param("org", organizationId).param("id", recordId).param("reason", input.reason().trim())
                .param("actor", actorId).update();
        if (added == 0) {
            throw conflict("Permanent deletion of this record is already waiting for approval");
        }
    }

    public void cancel(long organizationId, long actorId, long recordId) {
        lock(organizationId, recordId);
        PendingRequest request = pendingRequest(organizationId, recordId, true);
        if (request.requestedByUserId() != actorId) {
            throw forbidden("Only the person who asked can cancel this request");
        }
        finish(organizationId, request.id(), "CANCELLED");
    }

    public void decide(long organizationId, long actorId, long recordId, DecisionInput input) {
        lock(organizationId, recordId);
        PendingRequest request = pendingRequest(organizationId, recordId, true);
        if (request.requestedByUserId() == actorId) {
            throw forbidden("Someone else must decide a request you made");
        }
        String comment = input.comment() == null || input.comment().isBlank() ? null : input.comment().trim();
        if (input.decision() == Decision.REJECTED && comment == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Give a reason for rejecting this request");
        }
        int added = db.sql("""
                INSERT INTO permanent_deletion_decisions(request_id,organization_id,approver_user_id,decision,comment)
                VALUES(:id,:org,:actor,:decision,:comment) ON CONFLICT DO NOTHING
                """).param("id", request.id()).param("org", organizationId).param("actor", actorId)
                .param("decision", input.decision().name()).param("comment", comment).update();
        if (added == 0) {
            throw conflict("You have already decided this request");
        }
        if (input.decision() == Decision.REJECTED) {
            finish(organizationId, request.id(), "REJECTED");
            return;
        }
        int approvals = db.sql("""
                SELECT COUNT(*) FROM permanent_deletion_decisions
                WHERE organization_id=:org AND request_id=:id AND decision='APPROVED'
                """).param("org", organizationId).param("id", request.id()).query(Integer.class).single();
        if (approvals >= APPROVALS_REQUIRED) {
            finish(organizationId, request.id(), "APPROVED");
            resolve(organizationId, actorId, recordId, "ERASED");
        }
    }

    private void putBack(long organizationId, KeptRow row) {
        if (!RESTORABLE_TABLES.contains(row.tableName())) {
            throw conflict("This type of record cannot be put back");
        }
        String columns = db.sql("""
                SELECT string_agg(quote_ident(column_name),',' ORDER BY ordinal_position)
                FROM information_schema.columns
                WHERE table_schema=current_schema() AND table_name=:table AND is_generated='NEVER'
                """).param("table", row.tableName()).query(String.class).single();
        db.sql("INSERT INTO " + row.tableName() + "(" + columns + ") SELECT " + columns
                        + " FROM jsonb_populate_record(NULL::" + row.tableName()
                        + ",(SELECT row_data FROM deleted_record_rows WHERE organization_id=:org AND id=:id))")
                .param("org", organizationId).param("id", row.id()).update();
    }

    /** Putting something back is a change, so the usual limits on closed years and published exams apply. */
    private void requireStillEditable(long organizationId, long recordId) {
        boolean editable = db.sql("""
                SELECT NOT EXISTS (
                  SELECT 1 FROM deleted_record_rows d
                  LEFT JOIN learning_posts post ON post.organization_id=d.organization_id
                    AND post.id=(d.row_data->>'post_id')::BIGINT
                  LEFT JOIN academic_years year ON year.organization_id=d.organization_id
                    AND year.id=COALESCE((d.row_data->>'academic_year_id')::BIGINT,post.academic_year_id)
                  LEFT JOIN examinations exam ON exam.organization_id=d.organization_id
                    AND exam.id=(d.row_data->>'examination_id')::BIGINT
                  WHERE d.organization_id=:org AND d.deleted_record_id=:id
                    AND (year.status NOT IN ('PLANNED','ACTIVE') OR exam.status<>'DRAFT'))
                """).param("org", organizationId).param("id", recordId).query(Boolean.class).single();
        if (!editable) {
            throw conflict("This cannot be put back because its academic year is closed or its exam is published");
        }
    }

    private void lock(long organizationId, long recordId) {
        String status = db.sql("SELECT status FROM deleted_records WHERE organization_id=:org AND id=:id FOR UPDATE")
                .param("org", organizationId).param("id", recordId).query(String.class).optional()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Removed record not found"));
        if (!status.equals("REMOVED")) {
            throw conflict("This record has already been put back or permanently deleted");
        }
    }

    private PendingRequest pendingRequest(long organizationId, long recordId, boolean required) {
        return db.sql("""
                SELECT id,requested_by_user_id FROM permanent_deletion_requests
                WHERE organization_id=:org AND deleted_record_id=:id AND status='PENDING' FOR UPDATE
                """).param("org", organizationId).param("id", recordId).query(PendingRequest.class).optional()
                .orElseGet(() -> {
                    if (required) {
                        throw conflict("There is no open request to delete this record");
                    }
                    return null;
                });
    }

    private void finish(long organizationId, long requestId, String status) {
        db.sql("""
                UPDATE permanent_deletion_requests SET status=:status,decided_at=CURRENT_TIMESTAMP
                WHERE organization_id=:org AND id=:id
                """).param("status", status).param("org", organizationId).param("id", requestId).update();
    }

    /** Either way the kept copy is emptied: the record is live again, or it is gone. Who and when stays. */
    private void resolve(long organizationId, long actorId, long recordId, String status) {
        db.sql("UPDATE deleted_record_rows SET row_data=NULL WHERE organization_id=:org AND deleted_record_id=:id")
                .param("org", organizationId).param("id", recordId).update();
        db.sql("""
                UPDATE deleted_records SET status=:status,resolved_by_user_id=:actor,resolved_at=CURRENT_TIMESTAMP
                WHERE organization_id=:org AND id=:id
                """).param("status", status).param("actor", actorId).param("org", organizationId)
                .param("id", recordId).update();
    }

    private static DeletionRequestView requestView(Row row, Map<Long, List<DecisionRow>> decisions,
                                                   Map<Long, String> names, long viewerId, boolean approver) {
        if (row.requestId() == null) {
            return null;
        }
        List<DecisionRow> made = decisions.getOrDefault(row.requestId(), List.of());
        boolean mine = row.requestedByUserId() == viewerId;
        return new DeletionRequestView(row.requestId(), row.reason(), row.requestedByUserId(),
                names.get(row.requestedByUserId()), row.requestCreatedAt(),
                APPROVALS_REQUIRED,
                made.stream().map(item -> new DecisionView(item.approverUserId(), names.get(item.approverUserId()),
                        item.decision(), item.comment(), item.decidedAt())).toList(),
                approver && !mine && made.stream().noneMatch(item -> item.approverUserId() == viewerId), mine);
    }

    private static ResponseStatusException conflict(String message) {
        return new ResponseStatusException(HttpStatus.CONFLICT, message);
    }

    private static ResponseStatusException forbidden(String message) {
        return new ResponseStatusException(HttpStatus.FORBIDDEN, message);
    }

    record Row(long id, String recordType, Long deletedByUserId, OffsetDateTime deletedAt, String title, String detail,
               Long personUserId, Long requestId, String reason, Long requestedByUserId,
               OffsetDateTime requestCreatedAt) {
    }

    record DecisionRow(long requestId, long approverUserId, Decision decision, String comment,
                       OffsetDateTime decidedAt) {
    }

    record KeptRow(long id, String tableName) {
    }

    record PendingRequest(long id, long requestedByUserId) {
    }
}

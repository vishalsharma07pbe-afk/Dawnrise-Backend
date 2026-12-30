package com.dawnrise.school.operations.students;

import com.dawnrise.school.operations.common.OperationsActor;
import com.dawnrise.school.operations.common.OperationsSupport;
import com.dawnrise.school.operations.common.PeopleDirectory;
import com.dawnrise.school.operations.common.PeopleDirectory.Person;
import com.dawnrise.school.operations.students.StudentRecordDtos.*;
import com.dawnrise.school.common.dto.PageResponse;
import com.dawnrise.school.school.exception.ResourceNotFoundException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;

import static com.dawnrise.school.operations.common.OperationsSupport.clean;

@Service
public class StudentRecordService {
    private static final String MODULE = "STUDENT_RECORD";
    static final String MANAGE = "STUDENT_RECORD_MANAGE";
    private static final int MAX_OPEN_CONCERNS = 10;

    private final JdbcClient db;
    private final OperationsSupport support;
    private final PeopleDirectory people;

    public StudentRecordService(JdbcClient db, OperationsSupport support, PeopleDirectory people) {
        this.db = db;
        this.support = support;
        this.people = people;
    }

    public PageResponse<RecordView> records(OperationsActor actor, String kind, String status, String query, int page, int size) {
        String where = """
                 FROM student_records WHERE organization_id=:org AND (:kind='' OR kind=:kind) AND (:status='' OR status=:status)
                  AND (:query='' OR POSITION(LOWER(:query) IN LOWER(student_name))>0) AND (:all OR recorded_by_user_id=:actor)
                """;
        String text = query.trim();
        boolean all = actor.can(MANAGE);
        long total = db.sql("SELECT COUNT(*)" + where).param("org", actor.organizationId()).param("kind", kind)
                .param("status", status).param("query", text).param("all", all).param("actor", actor.userId())
                .query(Long.class).single();
        List<RecordView> rows = db.sql("SELECT *" + where + " ORDER BY id DESC LIMIT :size OFFSET :offset")
                .param("org", actor.organizationId()).param("kind", kind).param("status", status).param("query", text)
                .param("all", all).param("actor", actor.userId()).param("size", size).param("offset", (long) page * size)
                .query(RecordView.class).list();
        return OperationsSupport.page(rows, page, size, total);
    }

    @Transactional
    public RecordView record(OperationsActor actor, RecordInput input) {
        long org = actor.organizationId();
        Person student = people.requireStudent(org, input.studentUserId());
        if (!actor.can(MANAGE)) {
            people.requireTaughtStudent(actor, input.studentUserId());
        }
        if (input.occurredOn().isAfter(support.today(org))) {
            throw new IllegalArgumentException("The date cannot be in the future");
        }
        long id = db.sql("""
                INSERT INTO student_records(organization_id,student_user_id,student_name,kind,title,details,occurred_on,
                    shared_with_family,status,recorded_by_user_id)
                VALUES(:org,:student,:name,:kind,:title,:details,:date,:shared,:status,:actor) RETURNING id
                """).param("org", org).param("student", student.userId()).param("name", student.displayName())
                .param("kind", input.kind()).param("title", input.title().trim()).param("details", clean(input.details()))
                .param("date", input.occurredOn()).param("shared", input.sharedWithFamily())
                .param("status", input.kind().equals("DISCIPLINE") ? "OPEN" : "RECORDED").param("actor", actor.userId())
                .query(Long.class).single();
        support.audit(actor, MODULE, "RECORD", id, "RECORDED", input.kind());
        return find(actor, id, false);
    }

    @Transactional
    public RecordView outcome(OperationsActor actor, long id, OutcomeInput input) {
        RecordView current = find(actor, id, true);
        OperationsSupport.requireVersion(current.version(), input.expectedVersion());
        if (current.status().equals("CLOSED") || current.status().equals("WITHDRAWN")) {
            throw new IllegalStateException("This record is already closed");
        }
        if (input.status().equals("CLOSED")) {
            if (!current.status().equals("OPEN")) {
                throw new IllegalStateException("Only a discipline case can be closed");
            }
            if (!actor.can(MANAGE)) {
                throw new org.springframework.security.access.AccessDeniedException("Only school leaders can close a case");
            }
        }
        db.sql("""
                UPDATE student_records SET status=:status,outcome=:outcome,version=version+1,updated_at=CURRENT_TIMESTAMP
                WHERE organization_id=:org AND id=:id
                """).param("status", input.status()).param("outcome", input.outcome().trim())
                .param("org", actor.organizationId()).param("id", id).update();
        support.audit(actor, MODULE, "RECORD", id, input.status(), input.outcome().trim());
        return find(actor, id, false);
    }

    public List<FamilyRecord> familyRecords(OperationsActor actor, long student) {
        people.requireSelfOrGuardian(actor, student);
        return db.sql("""
                SELECT id,kind,title,details,occurred_on,status FROM student_records
                WHERE organization_id=:org AND student_user_id=:student AND shared_with_family AND status<>'WITHDRAWN'
                ORDER BY occurred_on DESC,id DESC LIMIT 100
                """).param("org", actor.organizationId()).param("student", student).query(FamilyRecord.class).list();
    }

    public Overview overview(long org) {
        LocalDate month = support.today(org).withDayOfMonth(1);
        return db.sql("""
                SELECT COUNT(r.id) FILTER(WHERE r.status='OPEN') open_discipline,
                       COUNT(r.id) FILTER(WHERE r.status='CLOSED' AND (r.updated_at AT TIME ZONE s.time_zone_id)::date>=:month)
                         closed_this_month,
                       COUNT(r.id) FILTER(WHERE r.kind='CONCERN' AND r.status<>'WITHDRAWN' AND r.occurred_on>=:month)
                         concerns_this_month,
                       COUNT(r.id) FILTER(WHERE r.kind='APPRECIATION' AND r.status<>'WITHDRAWN' AND r.occurred_on>=:month)
                         appreciations_this_month,
                       COUNT(r.id) FILTER(WHERE r.kind='ACHIEVEMENT' AND r.status<>'WITHDRAWN' AND r.occurred_on>=:month)
                         achievements_this_month,
                       (SELECT COUNT(*) FROM family_concerns WHERE organization_id=:org AND status='OPEN') open_family_concerns
                FROM schools s LEFT JOIN student_records r ON r.organization_id=s.id WHERE s.id=:org GROUP BY s.id
                """).param("org", org).param("month", month).query(Overview.class).single();
    }

    public List<ConcernView> concerns(long org, boolean answered) {
        return db.sql("SELECT * FROM family_concerns WHERE organization_id=:org AND status=:status ORDER BY "
                        + (answered ? "replied_at DESC" : "id") + " LIMIT 200")
                .param("org", org).param("status", answered ? "ANSWERED" : "OPEN").query(ConcernView.class).list();
    }

    public List<ConcernView> myConcerns(OperationsActor actor) {
        return db.sql("SELECT * FROM family_concerns WHERE organization_id=:org AND raised_by_user_id=:actor ORDER BY id DESC LIMIT 50")
                .param("org", actor.organizationId()).param("actor", actor.userId()).query(ConcernView.class).list();
    }

    @Transactional
    public ConcernView raise(OperationsActor actor, String name, ConcernInput input) {
        long open = db.sql("SELECT COUNT(*) FROM family_concerns WHERE organization_id=:org AND raised_by_user_id=:actor AND status='OPEN'")
                .param("org", actor.organizationId()).param("actor", actor.userId()).query(Long.class).single();
        if (open >= MAX_OPEN_CONCERNS) {
            throw new IllegalStateException("You already have " + open + " messages waiting for a reply");
        }
        long id = db.sql("""
                INSERT INTO family_concerns(organization_id,kind,subject,message,raised_by_user_id,raised_by_name)
                VALUES(:org,:kind,:subject,:message,:actor,:name) RETURNING id
                """).param("org", actor.organizationId()).param("kind", input.kind()).param("subject", input.subject().trim())
                .param("message", input.message().trim()).param("actor", actor.userId()).param("name", name)
                .query(Long.class).single();
        return concern(actor.organizationId(), id, false);
    }

    @Transactional
    public ConcernView reply(OperationsActor actor, long id, ReplyInput input) {
        ConcernView current = concern(actor.organizationId(), id, true);
        OperationsSupport.requireVersion(current.version(), input.expectedVersion());
        if (current.status().equals("ANSWERED")) {
            throw new IllegalStateException("This message already has a reply");
        }
        db.sql("""
                UPDATE family_concerns SET status='ANSWERED',reply=:reply,replied_by_user_id=:actor,
                    replied_at=CURRENT_TIMESTAMP,version=version+1 WHERE organization_id=:org AND id=:id
                """).param("reply", input.reply().trim()).param("actor", actor.userId()).param("org", actor.organizationId())
                .param("id", id).update();
        support.audit(actor, MODULE, "CONCERN", id, "ANSWERED", null);
        return concern(actor.organizationId(), id, false);
    }

    private ConcernView concern(long org, long id, boolean lock) {
        return db.sql("SELECT * FROM family_concerns WHERE organization_id=:org AND id=:id" + (lock ? " FOR UPDATE" : ""))
                .param("org", org).param("id", id).query(ConcernView.class).optional()
                .orElseThrow(() -> new ResourceNotFoundException("Message not found"));
    }

    private RecordView find(OperationsActor actor, long id, boolean lock) {
        return db.sql("SELECT * FROM student_records WHERE organization_id=:org AND id=:id AND (:all OR recorded_by_user_id=:actor)"
                        + (lock ? " FOR UPDATE" : "")).param("org", actor.organizationId()).param("id", id)
                .param("all", actor.can(MANAGE)).param("actor", actor.userId()).query(RecordView.class).optional()
                .orElseThrow(() -> new ResourceNotFoundException("Record not found"));
    }
}

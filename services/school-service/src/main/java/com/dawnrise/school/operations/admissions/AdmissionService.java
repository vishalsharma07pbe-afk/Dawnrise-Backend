package com.dawnrise.school.operations.admissions;

import com.dawnrise.school.common.dto.PageResponse;
import com.dawnrise.school.operations.admissions.AdmissionDtos.*;
import com.dawnrise.school.operations.common.OperationsActor;
import com.dawnrise.school.operations.common.OperationsSupport;
import com.dawnrise.school.operations.common.PeopleDirectory;
import com.dawnrise.school.school.exception.ResourceNotFoundException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static com.dawnrise.school.operations.common.OperationsSupport.clean;

@Service
public class AdmissionService {
    private static final String MODULE = "ADMISSIONS";
    private static final Map<String, List<String>> NEXT = Map.of(
            "ENQUIRY", List.of("APPLIED", "REJECTED", "WITHDRAWN"),
            "APPLIED", List.of("UNDER_REVIEW", "REJECTED", "WITHDRAWN"),
            "UNDER_REVIEW", List.of("OFFERED", "REJECTED", "WITHDRAWN"),
            "OFFERED", List.of("CONFIRMED", "REJECTED", "WITHDRAWN"),
            "REJECTED", List.of("UNDER_REVIEW"),
            "WITHDRAWN", List.of("APPLIED"),
            "CONFIRMED", List.of());
    private static final Set<String> REASON_REQUIRED = Set.of("REJECTED", "WITHDRAWN");

    private final JdbcClient db;
    private final PeopleDirectory people;
    private final OperationsSupport support;

    public AdmissionService(JdbcClient db, PeopleDirectory people, OperationsSupport support) {
        this.db = db;
        this.people = people;
        this.support = support;
    }

    public PageResponse<ApplicationView> applications(long org, String status, String query, int page, int size) {
        String source = """
                 FROM admission_applications WHERE organization_id=:org AND (:status='' OR status=:status)
                  AND (:query='' OR POSITION(LOWER(:query) IN LOWER(applicant_name))>0
                       OR POSITION(LOWER(:query) IN LOWER(guardian_name))>0
                       OR POSITION(LOWER(:query) IN LOWER(application_number))>0
                       OR POSITION(:query IN guardian_phone)>0)
                """;
        long total = db.sql("SELECT COUNT(*)" + source).param("org", org).param("status", status)
                .param("query", query.trim()).query(Long.class).single();
        List<ApplicationView> rows = db.sql("SELECT *" + source + " ORDER BY id DESC LIMIT :size OFFSET :offset")
                .param("org", org).param("status", status).param("query", query.trim()).param("size", size)
                .param("offset", (long) page * size).query(ApplicationView.class).list();
        return OperationsSupport.page(rows, page, size, total);
    }

    public ApplicationDetail application(long org, long id) {
        ApplicationView view = find(org, id, false);
        return new ApplicationDetail(view, NEXT.get(view.status()), support.history(org, MODULE, "APPLICATION", id));
    }

    @Transactional
    public ApplicationDetail create(OperationsActor actor, ApplicationInput input) {
        long org = actor.organizationId();
        String number = support.nextNumber(org, "ADM", support.today(org).getYear());
        long id = bind(db.sql("""
                INSERT INTO admission_applications(organization_id,application_number,applicant_name,date_of_birth,gender,
                    grade_applied,admission_session,guardian_name,guardian_phone,guardian_email,previous_school,source,
                    follow_up_on,notes,created_by_user_id)
                VALUES(:org,:number,:applicant,:birth,:gender,:grade,:session,:guardian,:phone,:email,:previous,:source,
                    :followUp,:notes,:actor) RETURNING id
                """), input).param("org", org).param("number", number).param("actor", actor.userId())
                .query(Long.class).single();
        support.audit(actor, MODULE, "APPLICATION", id, "CREATED", number);
        return application(org, id);
    }

    @Transactional
    public ApplicationDetail update(OperationsActor actor, long id, ApplicationInput input) {
        if (input.expectedVersion() == null) {
            throw new IllegalArgumentException("The current version is required");
        }
        OperationsSupport.requireVersion(find(actor.organizationId(), id, true).version(), input.expectedVersion());
        bind(db.sql("""
                UPDATE admission_applications SET applicant_name=:applicant,date_of_birth=:birth,gender=:gender,
                    grade_applied=:grade,admission_session=:session,guardian_name=:guardian,guardian_phone=:phone,
                    guardian_email=:email,previous_school=:previous,source=:source,follow_up_on=:followUp,notes=:notes,
                    version=version+1,updated_at=CURRENT_TIMESTAMP
                WHERE organization_id=:org AND id=:id
                """), input).param("org", actor.organizationId()).param("id", id).update();
        support.audit(actor, MODULE, "APPLICATION", id, "UPDATED", null);
        return application(actor.organizationId(), id);
    }

    @Transactional
    public ApplicationDetail changeStatus(OperationsActor actor, long id, StatusInput input) {
        long org = actor.organizationId();
        ApplicationView current = find(org, id, true);
        OperationsSupport.requireVersion(current.version(), input.expectedVersion());
        if (!NEXT.get(current.status()).contains(input.status())) {
            throw new IllegalStateException("This application cannot move to that stage from where it is now");
        }
        String reason = clean(input.reason());
        if (REASON_REQUIRED.contains(input.status()) && reason == null) {
            throw new IllegalArgumentException("Give a reason for this decision");
        }
        boolean confirmed = input.status().equals("CONFIRMED");
        db.sql("""
                UPDATE admission_applications SET status=:status,confirmed_on=CAST(:confirmedOn AS DATE),
                    follow_up_on=CASE WHEN :closed THEN NULL ELSE follow_up_on END,
                    version=version+1,updated_at=CURRENT_TIMESTAMP
                WHERE organization_id=:org AND id=:id
                """).param("status", input.status()).param("confirmedOn", confirmed ? support.today(org) : null)
                .param("closed", confirmed || REASON_REQUIRED.contains(input.status()))
                .param("org", org).param("id", id).update();
        support.audit(actor, MODULE, "APPLICATION", id, input.status(), reason);
        return application(org, id);
    }

    /** Accounts are created in user management; this connects the admission to the student's account. */
    @Transactional
    public ApplicationDetail linkStudent(OperationsActor actor, long id, StudentLinkInput input) {
        long org = actor.organizationId();
        PeopleDirectory.Person student = people.requireStudentOrInvited(org, input.studentUserId());
        ApplicationView current = find(org, id, true);
        OperationsSupport.requireVersion(current.version(), input.expectedVersion());
        if (!current.status().equals("CONFIRMED")) {
            throw new IllegalStateException("Confirm the admission before linking a student account");
        }
        boolean used = db.sql("""
                SELECT EXISTS(SELECT 1 FROM admission_applications WHERE organization_id=:org
                  AND student_user_id=:student AND id<>:id)
                """).param("org", org).param("student", student.userId()).param("id", id).query(Boolean.class).single();
        if (used) {
            throw new IllegalStateException("This student account is already linked to another admission");
        }
        db.sql("""
                UPDATE admission_applications SET student_user_id=:student,version=version+1,updated_at=CURRENT_TIMESTAMP
                WHERE organization_id=:org AND id=:id
                """).param("student", student.userId()).param("org", org).param("id", id).update();
        support.audit(actor, MODULE, "APPLICATION", id, "STUDENT_LINKED", student.displayName());
        return application(org, id);
    }

    public Overview overview(long org) {
        LocalDate today = support.today(org);
        Totals totals = db.sql("""
                SELECT COUNT(*) enquiries,COUNT(*) FILTER(WHERE status<>'ENQUIRY') applications,
                       COUNT(*) FILTER(WHERE status='UNDER_REVIEW') under_review,
                       COUNT(*) FILTER(WHERE status='CONFIRMED') confirmed,
                       COUNT(*) FILTER(WHERE status='REJECTED') rejected,
                       COUNT(*) FILTER(WHERE follow_up_on<=:today) follow_ups
                FROM admission_applications WHERE organization_id=:org
                """).param("today", today).param("org", org).query(Totals.class).single();
        List<GradeTotal> grades = db.sql("""
                SELECT MIN(grade_applied) class_name,COUNT(*) FILTER(WHERE status<>'ENQUIRY') applications,
                       COUNT(*) FILTER(WHERE status='CONFIRMED') confirmed
                FROM admission_applications WHERE organization_id=:org GROUP BY LOWER(grade_applied)
                HAVING COUNT(*) FILTER(WHERE status<>'ENQUIRY')>0 ORDER BY applications DESC,class_name LIMIT 20
                """).param("org", org).query(GradeTotal.class).list();
        List<MonthTotal> months = db.sql("""
                SELECT TO_CHAR(m.month,'YYYY-MM') "month",COUNT(a.id) admissions
                FROM GENERATE_SERIES(CAST(:month AS DATE)-INTERVAL '5 months',CAST(:month AS DATE),INTERVAL '1 month') m(month)
                LEFT JOIN admission_applications a ON a.organization_id=:org AND a.confirmed_on>=m.month
                  AND a.confirmed_on<m.month+INTERVAL '1 month'
                GROUP BY m.month ORDER BY m.month
                """).param("month", today.withDayOfMonth(1)).param("org", org).query(MonthTotal.class).list();
        BigDecimal conversion = totals.applications() == 0 ? BigDecimal.ZERO
                : BigDecimal.valueOf(totals.confirmed() * 100).divide(BigDecimal.valueOf(totals.applications()), 1,
                RoundingMode.HALF_UP);
        return new Overview(totals.enquiries(), totals.applications(), totals.underReview(), totals.confirmed(),
                totals.rejected(), conversion, totals.followUps(), grades, months);
    }

    private ApplicationView find(long org, long id, boolean lock) {
        return db.sql("SELECT * FROM admission_applications WHERE organization_id=:org AND id=:id"
                        + (lock ? " FOR UPDATE" : "")).param("org", org).param("id", id)
                .query(ApplicationView.class).optional()
                .orElseThrow(() -> new ResourceNotFoundException("Application not found"));
    }

    private static JdbcClient.StatementSpec bind(JdbcClient.StatementSpec statement, ApplicationInput input) {
        return statement.param("applicant", input.applicantName().trim()).param("birth", input.dateOfBirth())
                .param("gender", input.gender()).param("grade", input.gradeApplied().trim())
                .param("session", input.admissionSession().trim()).param("guardian", input.guardianName().trim())
                .param("phone", input.guardianPhone().trim()).param("email", clean(input.guardianEmail()))
                .param("previous", clean(input.previousSchool())).param("source", input.source())
                .param("followUp", input.followUpOn()).param("notes", clean(input.notes()));
    }

    record Totals(long enquiries, long applications, long underReview, long confirmed, long rejected, long followUps) {}
}

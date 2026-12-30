package com.dawnrise.school.operations.departments;

import com.dawnrise.school.operations.common.OperationsActor;
import com.dawnrise.school.operations.common.OperationsSupport;
import com.dawnrise.school.operations.departments.DepartmentDtos.*;
import com.dawnrise.school.operations.inventory.InventoryDtos.ItemView;
import com.dawnrise.school.school.exception.ResourceNotFoundException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;

import static com.dawnrise.school.operations.common.OperationsSupport.clean;

@Service
public class DepartmentService {
    private static final String MODULE = "DEPARTMENT";
    private static final String BY_PRIORITY =
            " ORDER BY CASE priority WHEN 'URGENT' THEN 0 WHEN 'HIGH' THEN 1 ELSE 2 END,id LIMIT ";

    private final JdbcClient db;
    private final OperationsSupport support;

    public DepartmentService(JdbcClient db, OperationsSupport support) {
        this.db = db;
        this.support = support;
    }

    public List<RequestView> requests(OperationsActor actor, Department department, boolean closed) {
        requireOwn(actor, department);
        return closed ? db.sql("""
                SELECT * FROM department_requests WHERE organization_id=:org AND department=:department
                  AND status IN ('RESOLVED','CANCELLED') ORDER BY closed_at DESC,id DESC LIMIT 200
                """).param("org", actor.organizationId()).param("department", department.name()).query(RequestView.class).list()
                : waiting(actor.organizationId(), department, 200);
    }

    private List<RequestView> waiting(long org, Department department, int limit) {
        return db.sql("SELECT * FROM department_requests WHERE organization_id=:org AND department=:department"
                        + " AND status IN ('OPEN','IN_PROGRESS')" + BY_PRIORITY + limit)
                .param("org", org).param("department", department.name()).query(RequestView.class).list();
    }

    public List<RequestView> mine(OperationsActor actor) {
        return db.sql("""
                SELECT * FROM department_requests WHERE organization_id=:org AND raised_by_user_id=:actor
                ORDER BY id DESC LIMIT 100
                """).param("org", actor.organizationId()).param("actor", actor.userId()).query(RequestView.class).list();
    }

    @Transactional
    public RequestView raise(OperationsActor actor, Department department, RequestInput input) {
        long id = db.sql("""
                INSERT INTO department_requests(organization_id,department,title,details,location,priority,raised_by_user_id)
                VALUES(:org,:department,:title,:details,:location,:priority,:actor) RETURNING id
                """).param("org", actor.organizationId()).param("department", department.name())
                .param("title", input.title().trim()).param("details", clean(input.details()))
                .param("location", input.location().trim()).param("priority", input.priority())
                .param("actor", actor.userId()).query(Long.class).single();
        support.audit(actor, MODULE, "REQUEST", id, "RAISED", null);
        return request(actor.organizationId(), id, false);
    }

    /** The department moves a request along. The person who raised it may only cancel it while nobody has started. */
    @Transactional
    public RequestView progress(OperationsActor actor, long id, ProgressInput input) {
        RequestView current = request(actor.organizationId(), id, true);
        boolean own = actor.can(Department.valueOf(current.department()).permission());
        if (!own && current.raisedByUserId() != actor.userId()) {
            throw new ResourceNotFoundException("Request not found");
        }
        if (!own && !(current.status().equals("OPEN") && input.status().equals("CANCELLED"))) {
            throw new AccessDeniedException("Only the department can change this request");
        }
        OperationsSupport.requireVersion(current.version(), input.expectedVersion());
        if (current.closedAt() != null) {
            throw new IllegalStateException("This request is closed. Raise a new one if the problem is back.");
        }
        String outcome = clean(input.outcome());
        boolean closes = input.status().equals("RESOLVED") || input.status().equals("CANCELLED");
        if (closes && outcome == null) {
            throw new IllegalArgumentException("Say what was done, or why this is cancelled");
        }
        db.sql("""
                UPDATE department_requests SET status=:status,assigned_to=:assigned,outcome=:outcome,
                    closed_at=CASE WHEN :closes THEN CURRENT_TIMESTAMP END,version=version+1,updated_at=CURRENT_TIMESTAMP
                WHERE organization_id=:org AND id=:id
                """).param("status", input.status()).param("assigned", own ? clean(input.assignedTo()) : current.assignedTo())
                .param("outcome", outcome).param("closes", closes).param("org", actor.organizationId()).param("id", id).update();
        support.audit(actor, MODULE, "REQUEST", id, input.status(), outcome);
        return request(actor.organizationId(), id, false);
    }

    public List<SessionView> sessions(OperationsActor actor, Department department, LocalDate from, LocalDate to) {
        requireOwn(actor, department);
        if (to.isBefore(from) || ChronoUnit.DAYS.between(from, to) > 92) {
            throw new IllegalArgumentException("Choose a period of up to three months");
        }
        return db.sql("""
                SELECT * FROM department_sessions WHERE organization_id=:org AND department=:department
                  AND session_date BETWEEN :from AND :to ORDER BY session_date,starts_at,id
                """).param("org", actor.organizationId()).param("department", department.name()).param("from", from)
                .param("to", to).query(SessionView.class).list();
    }

    @Transactional
    public SessionView saveSession(OperationsActor actor, Department department, Long id, SessionInput input) {
        requireOwn(actor, department);
        long org = actor.organizationId();
        if (!input.endsAt().isAfter(input.startsAt())) {
            throw new IllegalArgumentException("The end time must be after the start time");
        }
        if (input.sessionDate().isBefore(support.today(org))) {
            throw new IllegalArgumentException("Choose today or a later date");
        }
        if (id != null) {
            if (input.expectedVersion() == null) {
                throw new IllegalArgumentException("The current version is required");
            }
            planned(org, department, id, input.expectedVersion());
        }
        // One booking at a time per school and day, so that two people cannot take the same place together.
        db.sql("SELECT pg_advisory_xact_lock(hashtextextended(:key,0))")
                .param("key", "department-session:" + org + ":" + input.sessionDate()).query((row, index) -> 1).single();
        db.sql("""
                SELECT title FROM department_sessions WHERE organization_id=:org AND status='PLANNED' AND session_date=:date
                  AND LOWER(place)=LOWER(:place) AND starts_at<:ends AND ends_at>:starts AND id<>:id LIMIT 1
                """).param("org", org).param("date", input.sessionDate()).param("place", input.place().trim())
                .param("ends", input.endsAt()).param("starts", input.startsAt()).param("id", id == null ? 0 : id)
                .query(String.class).optional().ifPresent(title -> {
                    throw new IllegalStateException("This place is already booked at that time for: " + title);
                });
        JdbcClient.StatementSpec statement = id == null ? db.sql("""
                INSERT INTO department_sessions(organization_id,department,title,place,led_by,session_date,starts_at,ends_at,note,
                    created_by_user_id)
                VALUES(:org,:department,:title,:place,:led,:date,:starts,:ends,:note,:actor) RETURNING id
                """).param("actor", actor.userId()) : db.sql("""
                UPDATE department_sessions SET title=:title,place=:place,led_by=:led,session_date=:date,starts_at=:starts,
                    ends_at=:ends,note=:note,version=version+1,updated_at=CURRENT_TIMESTAMP
                WHERE organization_id=:org AND department=:department AND id=:id RETURNING id
                """).param("id", id);
        long saved = statement.param("org", org).param("department", department.name()).param("title", input.title().trim())
                .param("place", input.place().trim()).param("led", clean(input.ledBy())).param("date", input.sessionDate())
                .param("starts", input.startsAt()).param("ends", input.endsAt()).param("note", clean(input.note()))
                .query(Long.class).single();
        support.audit(actor, MODULE, "SESSION", saved, id == null ? "PLANNED" : "CHANGED", input.title().trim());
        return session(org, department, saved, false);
    }

    @Transactional
    public SessionView finishSession(OperationsActor actor, Department department, long id, SessionStatusInput input) {
        requireOwn(actor, department);
        long org = actor.organizationId();
        SessionView current = planned(org, department, id, input.expectedVersion());
        if (input.status().equals("COMPLETED") && current.sessionDate().isAfter(support.today(org))) {
            throw new IllegalArgumentException("A session can be completed on its day, not before");
        }
        String note = clean(input.note());
        if (input.status().equals("CANCELLED") && note == null) {
            throw new IllegalArgumentException("Give a reason for cancelling");
        }
        db.sql("""
                UPDATE department_sessions SET status=:status,note=COALESCE(:note,note),version=version+1,
                    updated_at=CURRENT_TIMESTAMP WHERE organization_id=:org AND id=:id
                """).param("status", input.status()).param("note", note).param("org", org).param("id", id).update();
        support.audit(actor, MODULE, "SESSION", id, input.status(), note);
        return session(org, department, id, false);
    }

    public Overview overview(OperationsActor actor, Department department) {
        requireOwn(actor, department);
        long org = actor.organizationId();
        LocalDate today = support.today(org);
        Counts counts = db.sql("""
                SELECT COUNT(*) FILTER(WHERE r.status='OPEN') open,
                       COUNT(*) FILTER(WHERE r.status IN ('OPEN','IN_PROGRESS') AND r.priority='URGENT') urgent,
                       COUNT(*) FILTER(WHERE r.status='IN_PROGRESS') in_progress,
                       COUNT(*) FILTER(WHERE r.status='RESOLVED'
                         AND (r.closed_at AT TIME ZONE s.time_zone_id)::date>=:month) resolved
                FROM schools s LEFT JOIN department_requests r ON r.organization_id=s.id AND r.department=:department
                WHERE s.id=:org
                """).param("org", org).param("department", department.name()).param("month", today.withDayOfMonth(1))
                .query(Counts.class).single();
        List<SessionView> upcoming = db.sql("""
                SELECT * FROM department_sessions WHERE organization_id=:org AND department=:department AND status='PLANNED'
                  AND session_date BETWEEN :today AND :until ORDER BY session_date,starts_at,id LIMIT 50
                """).param("org", org).param("department", department.name()).param("today", today)
                .param("until", today.plusDays(7)).query(SessionView.class).list();
        long sessionsToday = db.sql("""
                SELECT COUNT(*) FROM department_sessions WHERE organization_id=:org AND department=:department
                  AND status<>'CANCELLED' AND session_date=:today
                """).param("org", org).param("department", department.name()).param("today", today).query(Long.class).single();
        List<ItemView> stock = db.sql("""
                SELECT * FROM inventory_items WHERE organization_id=:org AND category=:category
                  AND (quantity<minimum_quantity OR quantity=0 OR damaged>0) ORDER BY (quantity=0) DESC,LOWER(name),id LIMIT 20
                """).param("org", org).param("category", department.stockCategory).query(ItemView.class).list();
        return new Overview(counts.open(), counts.urgent(), counts.inProgress(), counts.resolved(), sessionsToday,
                waiting(org, department, 6), upcoming, stock);
    }

    private static void requireOwn(OperationsActor actor, Department department) {
        if (!actor.can(department.permission())) {
            throw new AccessDeniedException("You do not run this department");
        }
    }

    private RequestView request(long org, long id, boolean lock) {
        return db.sql("SELECT * FROM department_requests WHERE organization_id=:org AND id=:id" + (lock ? " FOR UPDATE" : ""))
                .param("org", org).param("id", id).query(RequestView.class).optional()
                .orElseThrow(() -> new ResourceNotFoundException("Request not found"));
    }

    private SessionView session(long org, Department department, long id, boolean lock) {
        return db.sql("SELECT * FROM department_sessions WHERE organization_id=:org AND department=:department AND id=:id"
                        + (lock ? " FOR UPDATE" : "")).param("org", org).param("department", department.name()).param("id", id)
                .query(SessionView.class).optional().orElseThrow(() -> new ResourceNotFoundException("Session not found"));
    }

    private SessionView planned(long org, Department department, long id, long expectedVersion) {
        SessionView current = session(org, department, id, true);
        OperationsSupport.requireVersion(current.version(), expectedVersion);
        if (!current.status().equals("PLANNED")) {
            throw new IllegalStateException("This session is already finished or cancelled");
        }
        return current;
    }

    record Counts(long open, long urgent, long inProgress, long resolved) {}
}

package com.dawnrise.school.operations.visitors;

import com.dawnrise.school.operations.common.OperationsActor;
import com.dawnrise.school.operations.common.OperationsSupport;
import com.dawnrise.school.school.exception.ResourceNotFoundException;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;

import static com.dawnrise.school.operations.common.OperationsSupport.clean;

@Service
public class VisitorService {
    private final JdbcClient db;
    private final OperationsSupport support;

    public VisitorService(JdbcClient db, OperationsSupport support) {
        this.db = db;
        this.support = support;
    }

    /** People still inside are always listed, whatever day they arrived. */
    public List<VisitorView> onDate(long org, LocalDate date) {
        return db.sql("""
                SELECT v.* FROM visitors v JOIN schools s ON s.id=v.organization_id
                WHERE v.organization_id=:org AND (v.left_at IS NULL
                  OR (v.arrived_at AT TIME ZONE s.time_zone_id)::date=:date)
                ORDER BY (v.left_at IS NULL) DESC,v.arrived_at DESC LIMIT 500
                """).param("org", org).param("date", date).query(VisitorView.class).list();
    }

    @Transactional
    public VisitorView signIn(OperationsActor actor, VisitorInput input) {
        String badge = clean(input.badgeNumber());
        if (badge != null && db.sql("""
                SELECT EXISTS(SELECT 1 FROM visitors WHERE organization_id=:org AND left_at IS NULL
                  AND UPPER(badge_number)=UPPER(:badge))
                """).param("org", actor.organizationId()).param("badge", badge).query(Boolean.class).single()) {
            throw new IllegalStateException("Badge " + badge + " is in use. Sign that visitor out first.");
        }
        long id = db.sql("""
                INSERT INTO visitors(organization_id,visitor_name,phone,purpose,meeting_with,badge_number,recorded_by_user_id)
                VALUES(:org,:name,:phone,:purpose,:meeting,:badge,:actor) RETURNING id
                """).param("org", actor.organizationId()).param("name", input.visitorName().trim()).param("phone", input.phone())
                .param("purpose", input.purpose().trim()).param("meeting", input.meetingWith().trim()).param("badge", badge)
                .param("actor", actor.userId()).query(Long.class).single();
        support.audit(actor, "VISITOR", "VISIT", id, "SIGNED_IN", null);
        return visitor(actor.organizationId(), id, false);
    }

    @Transactional
    public VisitorView signOut(OperationsActor actor, long id) {
        if (visitor(actor.organizationId(), id, true).leftAt() != null) {
            throw new IllegalStateException("This visitor has already been signed out");
        }
        db.sql("UPDATE visitors SET left_at=CURRENT_TIMESTAMP WHERE organization_id=:org AND id=:id")
                .param("org", actor.organizationId()).param("id", id).update();
        support.audit(actor, "VISITOR", "VISIT", id, "SIGNED_OUT", null);
        return visitor(actor.organizationId(), id, false);
    }

    public Overview overview(long org) {
        LocalDate today = support.today(org);
        List<VisitorView> inside = db.sql("""
                SELECT * FROM visitors WHERE organization_id=:org AND left_at IS NULL ORDER BY arrived_at LIMIT 100
                """).param("org", org).query(VisitorView.class).list();
        long arrived = db.sql("""
                SELECT COUNT(*) FROM visitors v JOIN schools s ON s.id=v.organization_id
                WHERE v.organization_id=:org AND (v.arrived_at AT TIME ZONE s.time_zone_id)::date=:today
                """).param("org", org).param("today", today).query(Long.class).single();
        return new Overview(arrived, inside.size(), inside);
    }

    private VisitorView visitor(long org, long id, boolean lock) {
        return db.sql("SELECT * FROM visitors WHERE organization_id=:org AND id=:id" + (lock ? " FOR UPDATE" : ""))
                .param("org", org).param("id", id).query(VisitorView.class).optional()
                .orElseThrow(() -> new ResourceNotFoundException("Visitor not found"));
    }

    public record VisitorInput(@NotBlank @Size(max = 160) String visitorName,
                               @NotBlank @Pattern(regexp = "[0-9+() -]{6,24}", message = "Enter a valid phone number") String phone,
                               @NotBlank @Size(max = 200) String purpose, @NotBlank @Size(max = 160) String meetingWith,
                               @Size(max = 24) String badgeNumber) {}

    public record VisitorView(long id, String visitorName, String phone, String purpose, String meetingWith, String badgeNumber,
                              OffsetDateTime arrivedAt, OffsetDateTime leftAt) {}

    public record Overview(long arrivedToday, long insideNow, List<VisitorView> inside) {}
}

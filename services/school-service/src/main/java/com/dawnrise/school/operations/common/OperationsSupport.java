package com.dawnrise.school.operations.common;

import com.dawnrise.school.common.dto.PageResponse;
import com.dawnrise.school.school.exception.ResourceNotFoundException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;

/** Dates, document numbers and audit entries shared by the operations modules. */
@Component
public class OperationsSupport {
    private final JdbcClient db;

    public OperationsSupport(JdbcClient db) {
        this.db = db;
    }

    /** Today's date where the school is, not where the server is. */
    public LocalDate today(long organizationId) {
        String zone = db.sql("SELECT time_zone_id FROM schools WHERE id=:org").param("org", organizationId)
                .query(String.class).optional()
                .orElseThrow(() -> new ResourceNotFoundException("School not found"));
        return LocalDate.now(ZoneId.of(zone));
    }

    /** Must be called inside the transaction that stores the numbered document. */
    public String nextNumber(long organizationId, String prefix, int year) {
        long value = db.sql("""
                INSERT INTO operations_document_counters(organization_id,document_type,document_year,last_value)
                VALUES(:org,:type,:year,1)
                ON CONFLICT(organization_id,document_type,document_year)
                DO UPDATE SET last_value=operations_document_counters.last_value+1
                RETURNING last_value
                """).param("org", organizationId).param("type", prefix).param("year", year)
                .query(Long.class).single();
        return "%s-%d-%05d".formatted(prefix, year, value);
    }

    public void audit(OperationsActor actor, String module, String entityType, long entityId, String action,
                      String detail) {
        db.sql("""
                INSERT INTO operations_audit(organization_id,module,entity_type,entity_id,action,actor_user_id,detail)
                VALUES(:org,:module,:type,:id,:action,:actor,:detail)
                """).param("org", actor.organizationId()).param("module", module).param("type", entityType)
                .param("id", entityId).param("action", action).param("actor", actor.userId())
                .param("detail", detail == null || detail.length() <= 1000 ? detail : detail.substring(0, 1000))
                .update();
    }

    public List<AuditEntry> history(long organizationId, String module, String entityType, long entityId) {
        return db.sql("""
                SELECT action,actor_user_id,detail,created_at FROM operations_audit
                WHERE organization_id=:org AND module=:module AND entity_type=:type AND entity_id=:id
                ORDER BY id DESC LIMIT 100
                """).param("org", organizationId).param("module", module).param("type", entityType)
                .param("id", entityId).query(AuditEntry.class).list();
    }

    public static void requireVersion(long current, long expected) {
        if (current != expected) {
            throw new OptimisticLockingFailureException(
                    "This record was changed by someone else. Reload it and try again.");
        }
    }

    public static String clean(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    public static <T> PageResponse<T> page(List<T> content, int page, int size, long total) {
        int pages = (int) ((total + size - 1) / size);
        return new PageResponse<>(content, page, size, total, pages, page == 0, page + 1 >= pages);
    }

    public record AuditEntry(String action, long actorUserId, String detail, OffsetDateTime createdAt) {}
}

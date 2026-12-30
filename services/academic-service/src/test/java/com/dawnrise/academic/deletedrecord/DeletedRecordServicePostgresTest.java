package com.dawnrise.academic.deletedrecord;

import com.dawnrise.academic.deletedrecord.DeletedRecordDtos.Decision;
import com.dawnrise.academic.deletedrecord.DeletedRecordDtos.DecisionInput;
import com.dawnrise.academic.deletedrecord.DeletedRecordDtos.DeletedRecordView;
import com.dawnrise.academic.deletedrecord.DeletedRecordDtos.DeletionRequestInput;
import com.dawnrise.academic.teacherassignment.integration.identity.BatchTeachingEligibilityResponse;
import com.dawnrise.academic.teacherassignment.integration.identity.IdentityTeacherEligibilityClient;
import com.dawnrise.academic.teacherassignment.integration.identity.TeachingEligibilityResponse;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class DeletedRecordServicePostgresTest {
    private static final long ORG = 7;
    private static final DecisionInput YES = new DecisionInput(Decision.APPROVED, null);

    private String name;
    private JdbcClient admin;
    private JdbcClient db;
    private TransactionTemplate transaction;
    private DeletedRecordService service;

    @BeforeEach
    void setUp() {
        String baseUrl = System.getenv("COMMUNICATION_TEST_DATABASE_URL");
        assumeTrue(baseUrl != null && !baseUrl.isBlank(), "Disposable PostgreSQL is required");
        assumeTrue("true".equals(System.getenv("COMMUNICATION_TEST_DATABASE_DISPOSABLE")),
                "Explicit disposable database confirmation is required");
        name = "deleted_records_" + UUID.randomUUID().toString().replace("-", "");
        admin = JdbcClient.create(new DriverManagerDataSource(baseUrl, "postgres", ""));
        admin.sql("CREATE DATABASE " + name).update();
        var source = new DriverManagerDataSource(baseUrl.replaceFirst("/[^/?]+(\\?|$)", "/" + name + "$1"), "postgres", "");
        Flyway.configure().dataSource(source).locations("filesystem:src/main/resources/db/migration").load().migrate();
        db = JdbcClient.create(source);
        transaction = new TransactionTemplate(new DataSourceTransactionManager(source));
        service = new DeletedRecordService(db, new IdentityTeacherEligibilityClient() {
            @Override
            public TeachingEligibilityResponse check(long organizationId, long userId) {
                return new TeachingEligibilityResponse(userId, organizationId, "Person " + userId, true, null);
            }

            @Override
            public BatchTeachingEligibilityResponse checkBatch(long organizationId, List<Long> userIds) {
                return new BatchTeachingEligibilityResponse(userIds.stream().map(id -> check(organizationId, id)).toList());
            }
        });
        db.sql("""
                INSERT INTO academic_years(id,organization_id,name,start_date,end_date,status)
                  VALUES(1,7,'2026-27','2026-04-01','2027-03-31','ACTIVE');
                INSERT INTO grade_levels(id,organization_id,academic_year_id,code,name,display_order) VALUES(2,7,1,'G4','Grade 4',1);
                INSERT INTO sections(id,organization_id,academic_year_id,grade_level_id,code,name,display_order) VALUES(3,7,1,2,'A','A',1);
                INSERT INTO teacher_assignments(id,organization_id,academic_year_id,grade_level_id,section_id,teacher_user_id,assignment_type)
                  VALUES(4,7,1,2,3,42,'CLASS_TEACHER');
                INSERT INTO grading_policies(id,organization_id,academic_year_id,grade_level_id,name,subject_pass_percentage,
                  overall_pass_percentage,absent_counts_as_failure,require_every_subject_to_pass,decimal_scale,rounding_mode,
                  created_by_user_id,updated_by_user_id) VALUES(5,7,1,2,'Primary policy',35,35,TRUE,TRUE,2,'HALF_UP',1,1);
                INSERT INTO grading_policy_bands(policy_id,organization_id,label,minimum_percentage,maximum_percentage,display_order)
                  VALUES(5,7,'A',50,100,1),(5,7,'B',0,49,2);
                """).update();
    }

    @AfterEach
    void cleanUp() {
        if (name != null) {
            admin.sql("DROP DATABASE " + name + " WITH (FORCE)").update();
        }
    }

    @Test
    void removedRecordIsKeptWithWhoRemovedItAndCanBePutBack() {
        remove("teacher_assignments", 4);
        DeletedRecordView kept = service.list(ORG, 1, true).getFirst();
        assertEquals("Class teacher", kept.title());
        assertEquals("Grade 4 A · 2026-27", kept.detail());
        assertEquals("Person 42", kept.personName());
        assertEquals("Person 99", kept.deletedByName());

        run(() -> service.restore(ORG, 1, kept.id()));
        assertEquals(42, db.sql("SELECT teacher_user_id FROM teacher_assignments WHERE id=4").query(Integer.class).single());
        assertTrue(service.list(ORG, 1, true).isEmpty());
        assertStatus(HttpStatus.CONFLICT, () -> service.restore(ORG, 1, kept.id()));
    }

    @Test
    void dependentRowsComeBackWithTheirParent() {
        remove("grading_policies", 5);
        assertEquals(0, count("grading_policy_bands"));
        run(() -> service.restore(ORG, 1, onlyRecord()));
        assertEquals(1, count("grading_policies"));
        assertEquals(2, count("grading_policy_bands"));
    }

    @Test
    void replacedRecordAndClosedYearAreNotPutBack() {
        remove("teacher_assignments", 4);
        long id = onlyRecord();
        db.sql("UPDATE academic_years SET status='CLOSED' WHERE id=1").update();
        assertStatus(HttpStatus.CONFLICT, () -> service.restore(ORG, 1, id));
        db.sql("UPDATE academic_years SET status='ACTIVE' WHERE id=1").update();
        db.sql("""
                INSERT INTO teacher_assignments(organization_id,academic_year_id,grade_level_id,section_id,teacher_user_id,assignment_type)
                VALUES(7,1,2,3,43,'CLASS_TEACHER')""").update();
        assertStatus(HttpStatus.CONFLICT, () -> service.restore(ORG, 1, id));
        assertEquals(id, onlyRecord());
    }

    @Test
    void erasingNeedsTwoApproversWhoAreNotTheRequester() {
        remove("teacher_assignments", 4);
        long id = onlyRecord();
        assertStatus(HttpStatus.CONFLICT, () -> service.decide(ORG, 2, id, YES));
        run(() -> service.request(ORG, 1, id, new DeletionRequestInput("Added by mistake")));
        assertStatus(HttpStatus.CONFLICT, () -> service.request(ORG, 2, id, new DeletionRequestInput("Again")));
        assertStatus(HttpStatus.CONFLICT, () -> service.restore(ORG, 1, id));
        assertStatus(HttpStatus.FORBIDDEN, () -> service.decide(ORG, 1, id, YES));

        run(() -> service.decide(ORG, 2, id, YES));
        assertStatus(HttpStatus.CONFLICT, () -> service.decide(ORG, 2, id, YES));
        assertEquals(1, db.sql("SELECT COUNT(row_data) FROM deleted_record_rows").query(Integer.class).single());
        assertFalse(service.list(ORG, 2, true).getFirst().request().canDecide());
        assertTrue(service.list(ORG, 3, true).getFirst().request().canDecide());

        run(() -> service.decide(ORG, 3, id, YES));
        assertEquals(0, db.sql("SELECT COUNT(row_data) FROM deleted_record_rows").query(Integer.class).single());
        assertEquals("ERASED", db.sql("SELECT status FROM deleted_records").query(String.class).single());
        assertStatus(HttpStatus.CONFLICT, () -> service.restore(ORG, 1, id));
    }

    @Test
    void rejectionKeepsTheRecordAndHistoryCannotBeDeleted() {
        remove("teacher_assignments", 4);
        long id = onlyRecord();
        run(() -> service.request(ORG, 1, id, new DeletionRequestInput("Added by mistake")));
        assertStatus(HttpStatus.BAD_REQUEST, () -> service.decide(ORG, 2, id, new DecisionInput(Decision.REJECTED, "")));
        run(() -> service.decide(ORG, 2, id, new DecisionInput(Decision.REJECTED, "Still needed")));
        assertNull(service.list(ORG, 1, true).getFirst().request());
        for (String table : new String[]{"deleted_record_rows", "deleted_records", "permanent_deletion_decisions",
                "permanent_deletion_requests"}) {
            assertThrows(DataAccessException.class, () -> db.sql("DELETE FROM " + table).update(), table);
        }
        run(() -> service.restore(ORG, 1, id));
        assertEquals(1, count("teacher_assignments"));
    }

    @Test
    void anotherSchoolCannotSeeOrTouchTheRecord() {
        remove("teacher_assignments", 4);
        long id = onlyRecord();
        assertTrue(service.list(8, 1, true).isEmpty());
        assertStatus(HttpStatus.NOT_FOUND, () -> service.restore(8, 1, id));
        assertStatus(HttpStatus.NOT_FOUND, () -> service.request(8, 1, id, new DeletionRequestInput("x")));
        assertStatus(HttpStatus.NOT_FOUND, () -> service.decide(8, 1, id, YES));
    }

    private void remove(String table, long id) {
        run(() -> {
            db.sql("SELECT set_config('dawnrise.actor_user_id','99',TRUE)").query(String.class).single();
            db.sql("DELETE FROM " + table + " WHERE id=" + id).update();
        });
    }

    private long onlyRecord() {
        return service.list(ORG, 1, true).getFirst().id();
    }

    private int count(String table) {
        return db.sql("SELECT COUNT(*) FROM " + table).query(Integer.class).single();
    }

    private void run(Runnable action) {
        transaction.executeWithoutResult(status -> action.run());
    }

    private void assertStatus(HttpStatus expected, Runnable action) {
        assertEquals(expected, assertThrows(ResponseStatusException.class, () -> run(action)).getStatusCode());
    }
}

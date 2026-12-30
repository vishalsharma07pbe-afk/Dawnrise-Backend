package com.dawnrise.school.operations;

import com.dawnrise.school.operations.common.OperationsActor;
import com.dawnrise.school.operations.departments.DepartmentDtos.*;
import com.dawnrise.school.operations.departments.DepartmentService;
import com.dawnrise.school.operations.students.StudentRecordDtos.ConcernInput;
import com.dawnrise.school.operations.students.StudentRecordDtos.OutcomeInput;
import com.dawnrise.school.operations.students.StudentRecordDtos.RecordInput;
import com.dawnrise.school.operations.students.StudentRecordDtos.ReplyInput;
import com.dawnrise.school.operations.students.StudentRecordService;
import com.dawnrise.school.operations.visitors.VisitorService;
import com.dawnrise.school.school.exception.ResourceNotFoundException;
import org.junit.jupiter.api.Test;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.security.access.AccessDeniedException;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;

class CampusModulesPostgresTest extends OperationsPostgresSupport {
    private static final OperationsActor SPORTS = new OperationsActor(1, 70, List.of("SPORTS_DEPARTMENT_MANAGE"));
    private static final OperationsActor TEACHER = new OperationsActor(1, 71, List.of("STUDENT_RECORD_CREATE"));
    private static final OperationsActor LEADER = new OperationsActor(1, 72, List.of("STUDENT_RECORD_MANAGE"));
    private static final OperationsActor PARENT = new OperationsActor(1, GUARDIAN, List.of());
    private final LocalDate today = LocalDate.now(ZoneId.of("Asia/Kolkata"));

    @Test
    void onlyTheDepartmentWorksOnARequest() {
        DepartmentService service = bean(DepartmentService.class);
        RequestView raised = service.raise(TEACHER, Department.SPORTS, new RequestInput("Net torn", null, "Court 1", "URGENT"));
        assertThatThrownBy(() -> service.requests(TEACHER, Department.SPORTS, false)).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> service.requests(SPORTS, Department.MUSIC, false)).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> service.progress(TEACHER, raised.id(), progress("RESOLVED", "Done", 0)))
                .isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> service.progress(SECOND, raised.id(), progress("CANCELLED", "No", 0)))
                .isInstanceOf(ResourceNotFoundException.class);
        assertThat(service.overview(SPORTS, Department.SPORTS)).satisfies(view -> {
            assertThat(view.open()).isEqualTo(1);
            assertThat(view.urgent()).isEqualTo(1);
            assertThat(view.waiting()).hasSize(1);
        });
        service.progress(SPORTS, raised.id(), progress("IN_PROGRESS", null, 0));
        assertThatThrownBy(() -> service.progress(SPORTS, raised.id(), progress("RESOLVED", "Fixed", 0)))
                .isInstanceOf(OptimisticLockingFailureException.class);
        assertThatThrownBy(() -> service.progress(SPORTS, raised.id(), progress("RESOLVED", " ", 1)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(service.progress(SPORTS, raised.id(), progress("RESOLVED", "New net", 1)).closedAt()).isNotNull();
        assertThat(service.overview(SPORTS, Department.SPORTS).resolvedThisMonth()).isEqualTo(1);
        assertThat(service.mine(TEACHER)).singleElement().satisfies(item -> assertThat(item.outcome()).isEqualTo("New net"));
        assertThat(service.requests(new OperationsActor(2, 70, SPORTS.permissions()), Department.SPORTS, true)).isEmpty();
    }

    @Test
    void aPlaceIsBookedOnceAtATime() throws Exception {
        DepartmentService service = bean(DepartmentService.class);
        assertThat(race(5, () -> service.saveSession(SPORTS, Department.SPORTS, null, session("Ground", 9, 10, null)))).isEqualTo(1);
        assertThatThrownBy(() -> service.saveSession(SPORTS, Department.SPORTS, null, session("ground", 9, 11, null)))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("already booked");
        SessionView next = service.saveSession(SPORTS, Department.SPORTS, null, session("Ground", 10, 11, null));
        assertThatThrownBy(() -> service.finishSession(SPORTS, Department.SPORTS, next.id(), new SessionStatusInput("CANCELLED", null, 0)))
                .isInstanceOf(IllegalArgumentException.class);
        service.finishSession(SPORTS, Department.SPORTS, next.id(), new SessionStatusInput("CANCELLED", "Rain", 0));
        service.saveSession(SPORTS, Department.SPORTS, null, session("Ground", 10, 11, null));
        assertThat(service.overview(SPORTS, Department.SPORTS).sessionsToday()).isEqualTo(2);
        assertThat(service.sessions(SPORTS, Department.SPORTS, today, today)).hasSize(3);
    }

    @Test
    void familiesSeeOnlySharedRecordsOfTheirOwnChild() {
        StudentRecordService service = bean(StudentRecordService.class);
        service.record(TEACHER, record(100, "APPRECIATION", true));
        var hidden = service.record(TEACHER, record(100, "CONCERN", false));
        var open = service.record(LEADER, record(100, "DISCIPLINE", true));
        assertThat(service.familyRecords(PARENT, 100)).extracting("kind").containsExactly("DISCIPLINE", "APPRECIATION");
        assertThatThrownBy(() -> service.familyRecords(PARENT, 101)).isInstanceOf(ResourceNotFoundException.class);

        assertThat(service.records(TEACHER, "", "", "", 0, 20).totalElements()).isEqualTo(2);
        assertThat(service.records(LEADER, "", "", "student 100", 0, 20).totalElements()).isEqualTo(3);
        assertThatThrownBy(() -> service.outcome(TEACHER, open.id(), new OutcomeInput("CLOSED", "Spoken to", 0)))
                .isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> service.outcome(LEADER, hidden.id(), new OutcomeInput("CLOSED", "No", 0)))
                .isInstanceOf(IllegalStateException.class);
        service.outcome(LEADER, open.id(), new OutcomeInput("CLOSED", "Spoken to", 0));
        assertThat(service.overview(1)).satisfies(view -> {
            assertThat(view.openDiscipline()).isZero();
            assertThat(view.closedThisMonth()).isEqualTo(1);
        });
        doThrow(new IllegalArgumentException("Choose a student from a class you teach"))
                .when(people).requireTaughtStudent(any(), eq(102L));
        assertThatThrownBy(() -> service.record(TEACHER, record(102, "CONCERN", true))).isInstanceOf(IllegalArgumentException.class);
        assertThat(service.record(LEADER, record(102, "CONCERN", true)).studentName()).isEqualTo("Student 102");
    }

    @Test
    void concernsAreAnsweredOnceAndStayPrivate() {
        StudentRecordService service = bean(StudentRecordService.class);
        var sent = service.raise(PARENT, "parent", new ConcernInput("QUESTION", "Bus", "When does it arrive?"));
        assertThat(service.myConcerns(TEACHER)).isEmpty();
        assertThat(service.concerns(2, false)).isEmpty();
        service.reply(LEADER, sent.id(), new ReplyInput("At 7:30", 0));
        assertThatThrownBy(() -> service.reply(LEADER, sent.id(), new ReplyInput("Again", 1))).isInstanceOf(IllegalStateException.class);
        assertThat(service.myConcerns(PARENT)).singleElement().satisfies(item -> assertThat(item.reply()).isEqualTo("At 7:30"));
    }

    @Test
    void visitorsAreSignedOutOnceAndBadgesAreNotShared() {
        VisitorService service = bean(VisitorService.class);
        var visitor = new VisitorService.VisitorInput("Ravi", "9800000000", "Meeting", "Principal", "V1");
        long id = service.signIn(ACTOR, visitor).id();
        assertThatThrownBy(() -> service.signIn(ACTOR, visitor)).isInstanceOf(IllegalStateException.class);
        assertThat(service.overview(1).insideNow()).isEqualTo(1);
        service.signOut(ACTOR, id);
        assertThatThrownBy(() -> service.signOut(ACTOR, id)).isInstanceOf(IllegalStateException.class);
        service.signIn(ACTOR, visitor);
        assertThat(service.onDate(1, today)).hasSize(2);
        assertThat(service.onDate(2, today)).isEmpty();
        assertThatThrownBy(() -> service.signOut(OTHER_SCHOOL, id)).isInstanceOf(ResourceNotFoundException.class);
    }

    private static ProgressInput progress(String status, String outcome, long version) {
        return new ProgressInput(status, "Team A", outcome, version);
    }

    private SessionInput session(String place, int from, int to, Long version) {
        return new SessionInput("Practice", place, "Coach", today, LocalTime.of(from, 0), LocalTime.of(to, 0), null, version);
    }

    private RecordInput record(long student, String kind, boolean shared) {
        return new RecordInput(student, kind, "Entry", null, today, shared);
    }
}

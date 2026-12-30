package com.dawnrise.school.operations;

import com.dawnrise.school.operations.admissions.AdmissionService;
import com.dawnrise.school.operations.common.OperationsActor;
import com.dawnrise.school.operations.common.OperationsSupport;
import com.dawnrise.school.operations.common.PeopleDirectory;
import com.dawnrise.school.operations.common.PeopleDirectory.Person;
import com.dawnrise.school.operations.departments.DepartmentService;
import com.dawnrise.school.operations.fees.FeeService;
import com.dawnrise.school.operations.hostel.HostelService;
import com.dawnrise.school.operations.inventory.InventoryService;
import com.dawnrise.school.operations.library.LibraryService;
import com.dawnrise.school.operations.payroll.PayrollService;
import com.dawnrise.school.operations.students.StudentRecordService;
import com.dawnrise.school.operations.transport.TransportService;
import com.dawnrise.school.operations.visitors.VisitorService;
import com.dawnrise.school.school.exception.ResourceNotFoundException;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.annotation.EnableTransactionManagement;

import javax.sql.DataSource;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Runs the real services and migrations on PostgreSQL; only the people lookup is stubbed. */
abstract class OperationsPostgresSupport {
    static final long GUARDIAN = 900;
    static final OperationsActor ACTOR = new OperationsActor(1, 50, List.of());
    static final OperationsActor SECOND = new OperationsActor(1, 51, List.of());
    static final OperationsActor OTHER_SCHOOL = new OperationsActor(2, 60, List.of());

    private AnnotationConfigApplicationContext context;
    PeopleDirectory people;
    JdbcTemplate jdbc;

    @BeforeEach
    void start() {
        String url = System.getenv("SCHOOL_NOTIFICATION_TEST_DATABASE_URL");
        Assumptions.assumeTrue(url != null && url.startsWith("jdbc:postgresql:") && !url.contains("_service_db"));
        context = new AnnotationConfigApplicationContext(Config.class);
        jdbc = new JdbcTemplate(bean(DataSource.class));
        jdbc.execute("TRUNCATE schools RESTART IDENTITY CASCADE");
        jdbc.update("""
                INSERT INTO schools(id,school_code,name,email,phone,status) VALUES
                (1,'ONE','One','one@test.invalid','111','ACTIVE'),(2,'TWO','Two','two@test.invalid','222','ACTIVE')
                """);
        people = bean(PeopleDirectory.class);
        for (long id = 100; id < 120; id++) {
            Person person = new Person(id, "Student " + id, "s" + id);
            when(people.requireStudent(1, id)).thenReturn(person);
            when(people.requireStudentOrInvited(1, id)).thenReturn(person);
            when(people.requireMember(1, id)).thenReturn(person);
        }
        for (long id = 200; id < 205; id++) {
            when(people.requireStaff(1, id)).thenReturn(new Person(id, "Staff " + id, "t" + id));
        }
        doThrow(new ResourceNotFoundException("Student not found")).when(people).requireSelfOrGuardian(any(), anyLong());
        org.mockito.Mockito.doNothing().when(people)
                .requireSelfOrGuardian(eq(new OperationsActor(1, GUARDIAN, List.of())), eq(100L));
    }

    @AfterEach
    void stop() {
        if (context != null) context.close();
    }

    <T> T bean(Class<T> type) {
        return context.getBean(type);
    }

    /** Starts every call at the same moment and returns how many succeeded. */
    long race(int calls, Callable<?> call) throws Exception {
        CountDownLatch go = new CountDownLatch(1);
        try (var pool = Executors.newFixedThreadPool(calls)) {
            var futures = java.util.stream.IntStream.range(0, calls).mapToObj(index -> pool.submit(() -> {
                go.await();
                try {
                    call.call();
                    return true;
                } catch (RuntimeException exception) {
                    return false;
                }
            })).toList();
            go.countDown();
            long succeeded = 0;
            for (var future : futures) if (future.get()) succeeded++;
            return succeeded;
        }
    }

    // Not a @Configuration, so the application context test does not pick it up.
    @EnableTransactionManagement
    @Import({OperationsSupport.class, FeeService.class, AdmissionService.class, PayrollService.class,
            TransportService.class, HostelService.class, LibraryService.class, InventoryService.class,
            DepartmentService.class, StudentRecordService.class, VisitorService.class})
    static class Config {
        @Bean DataSource dataSource() {
            var source = new DriverManagerDataSource(System.getenv("SCHOOL_NOTIFICATION_TEST_DATABASE_URL"),
                    System.getenv().getOrDefault("SCHOOL_NOTIFICATION_TEST_DATABASE_USER", "postgres"),
                    System.getenv().getOrDefault("SCHOOL_NOTIFICATION_TEST_DATABASE_PASSWORD", ""));
            Flyway.configure().dataSource(source).load().migrate();
            return source;
        }
        @Bean JdbcClient jdbcClient(DataSource source) { return JdbcClient.create(source); }
        @Bean DataSourceTransactionManager transactionManager(DataSource source) { return new DataSourceTransactionManager(source); }
        @Bean PeopleDirectory people() { return mock(PeopleDirectory.class); }
    }
}

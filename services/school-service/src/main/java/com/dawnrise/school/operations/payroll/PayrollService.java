package com.dawnrise.school.operations.payroll;

import com.dawnrise.school.operations.common.OperationsActor;
import com.dawnrise.school.operations.common.OperationsSupport;
import com.dawnrise.school.operations.common.PeopleDirectory;
import com.dawnrise.school.operations.payroll.PayrollDtos.*;
import com.dawnrise.school.school.exception.ResourceNotFoundException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import static java.util.stream.Collectors.groupingBy;
import static java.util.stream.Collectors.mapping;
import static java.util.stream.Collectors.toList;

@Service
public class PayrollService {
    private static final String MODULE = "PAYROLL";
    private static final String RUNS = """
            SELECT r.id,r.period_month,r.status,r.prepared_by_user_id,r.approved_by_user_id,r.paid_on,r.payment_reference,
                   r.return_reason,COUNT(p.id) staff_count,COALESCE(SUM(p.gross),0) gross,
                   COALESCE(SUM(p.deductions),0) deductions,COALESCE(SUM(p.net),0) net,r.version
            FROM payroll_runs r LEFT JOIN payroll_payslips p ON p.run_id=r.id AND p.organization_id=r.organization_id
            WHERE r.organization_id=:org
            """;

    private final JdbcClient db;
    private final PeopleDirectory people;
    private final OperationsSupport support;

    public PayrollService(JdbcClient db, PeopleDirectory people, OperationsSupport support) {
        this.db = db;
        this.people = people;
        this.support = support;
    }

    public List<SalaryView> salaries(long org) {
        Map<Long, List<Component>> components = db.sql("""
                SELECT c.salary_id,c.kind,c.name,c.amount FROM payroll_salary_components c
                JOIN payroll_salaries s ON s.id=c.salary_id AND s.organization_id=c.organization_id
                WHERE c.organization_id=:org AND s.status='ACTIVE' ORDER BY c.salary_id,c.position
                """).param("org", org).query((rs, row) -> Map.entry(rs.getLong("salary_id"),
                        new Component(rs.getString("kind"), rs.getString("name"), rs.getBigDecimal("amount"))))
                .list().stream().collect(groupingBy(Map.Entry::getKey, mapping(Map.Entry::getValue, toList())));
        return db.sql("""
                SELECT id,staff_user_id,staff_name,designation,effective_from FROM payroll_salaries
                WHERE organization_id=:org AND status='ACTIVE' ORDER BY LOWER(staff_name),id
                """).param("org", org).query(SalaryRow.class).list().stream().map(row -> {
                    List<Component> items = components.getOrDefault(row.id(), List.of());
                    BigDecimal gross = sum(items, "EARNING");
                    BigDecimal deductions = sum(items, "DEDUCTION");
                    return new SalaryView(row.id(), row.staffUserId(), row.staffName(), row.designation(),
                            row.effectiveFrom(), gross, deductions, gross.subtract(deductions), items);
                }).toList();
    }

    @Transactional
    public List<SalaryView> saveSalary(OperationsActor actor, SalaryInput input) {
        long org = actor.organizationId();
        BigDecimal gross = sum(input.components(), "EARNING");
        if (gross.signum() == 0) {
            throw new IllegalArgumentException("Add at least one earning, such as basic pay");
        }
        if (sum(input.components(), "DEDUCTION").compareTo(gross) > 0) {
            throw new IllegalArgumentException("Deductions cannot be more than earnings");
        }
        if (input.staffUserId() == actor.userId()) {
            throw new IllegalStateException("Someone else must set your own salary");
        }
        PeopleDirectory.Person staff = people.requireStaff(org, input.staffUserId());
        Long current = db.sql("""
                SELECT id FROM payroll_salaries WHERE organization_id=:org AND staff_user_id=:staff AND status='ACTIVE' FOR UPDATE
                """).param("org", org).param("staff", staff.userId()).query(Long.class).optional().orElse(null);
        if (!Objects.equals(current, input.expectedSalaryId())) {
            throw new OptimisticLockingFailureException("This salary was changed by someone else. Reload it and try again.");
        }
        if (current != null) {
            endSalaryRow(org, current);
        }
        long id = db.sql("""
                INSERT INTO payroll_salaries(organization_id,staff_user_id,staff_name,designation,effective_from,created_by_user_id)
                VALUES(:org,:staff,:name,:designation,:from,:actor) RETURNING id
                """).param("org", org).param("staff", staff.userId()).param("name", staff.displayName())
                .param("designation", OperationsSupport.clean(input.designation())).param("from", input.effectiveFrom())
                .param("actor", actor.userId()).query(Long.class).single();
        for (int index = 0; index < input.components().size(); index++) {
            Component item = input.components().get(index);
            db.sql("""
                    INSERT INTO payroll_salary_components(organization_id,salary_id,position,kind,name,amount)
                    VALUES(:org,:salary,:position,:kind,:name,:amount)
                    """).param("org", org).param("salary", id).param("position", index + 1).param("kind", item.kind())
                    .param("name", item.name().trim()).param("amount", item.amount()).update();
        }
        support.audit(actor, MODULE, "STAFF", staff.userId(), current == null ? "SALARY_CREATED" : "SALARY_REPLACED",
                "Salary " + id + (current == null ? "" : " replaces " + current));
        return salaries(org);
    }

    @Transactional
    public List<SalaryView> endSalary(OperationsActor actor, long id) {
        if (endSalaryRow(actor.organizationId(), id) == 0) {
            throw new ResourceNotFoundException("Active salary not found");
        }
        support.audit(actor, MODULE, "SALARY", id, "ENDED", null);
        return salaries(actor.organizationId());
    }

    public List<RunSummary> runs(long org) {
        return db.sql(RUNS + " GROUP BY r.id ORDER BY r.period_month DESC,r.id DESC LIMIT 60").param("org", org)
                .query(RunSummary.class).list();
    }

    public RunView run(long org, long id) {
        RunSummary summary = db.sql(RUNS + " AND r.id=:id GROUP BY r.id").param("org", org).param("id", id)
                .query(RunSummary.class).optional()
                .orElseThrow(() -> new ResourceNotFoundException("Payroll run not found"));
        return new RunView(summary, payslips("p.run_id=:id ORDER BY LOWER(p.staff_name),p.id", Map.of("org", org, "id", id)));
    }

    @Transactional
    public RunView createRun(OperationsActor actor, RunInput input) {
        long org = actor.organizationId();
        YearMonth month = YearMonth.parse(input.month());
        if (month.isAfter(YearMonth.from(support.today(org)))) {
            throw new IllegalArgumentException("Payroll cannot be prepared for a future month");
        }
        long id = db.sql("""
                INSERT INTO payroll_runs(organization_id,period_month,prepared_by_user_id) VALUES(:org,:month,:actor)
                ON CONFLICT DO NOTHING RETURNING id
                """).param("org", org).param("month", month.atDay(1)).param("actor", actor.userId())
                .query(Long.class).optional()
                .orElseThrow(() -> new IllegalStateException("Payroll for this month already exists"));
        int count = db.sql("""
                INSERT INTO payroll_payslips(organization_id,run_id,staff_user_id,staff_name,designation,gross,deductions)
                SELECT s.organization_id,:run,s.staff_user_id,s.staff_name,s.designation,
                       SUM(c.amount) FILTER(WHERE c.kind='EARNING'),COALESCE(SUM(c.amount) FILTER(WHERE c.kind='DEDUCTION'),0)
                FROM payroll_salaries s JOIN payroll_salary_components c ON c.salary_id=s.id AND c.organization_id=s.organization_id
                WHERE s.organization_id=:org AND s.status='ACTIVE' AND s.effective_from<=:end GROUP BY s.id
                """).param("run", id).param("org", org).param("end", month.atEndOfMonth()).update();
        if (count == 0) {
            throw new IllegalArgumentException("No staff have an active salary for this month");
        }
        db.sql("""
                INSERT INTO payroll_payslip_lines(organization_id,payslip_id,position,kind,name,amount)
                SELECT p.organization_id,p.id,c.position,c.kind,c.name,c.amount FROM payroll_payslips p
                JOIN payroll_salaries s ON s.organization_id=p.organization_id AND s.staff_user_id=p.staff_user_id AND s.status='ACTIVE'
                JOIN payroll_salary_components c ON c.salary_id=s.id AND c.organization_id=s.organization_id
                WHERE p.organization_id=:org AND p.run_id=:run
                """).param("org", org).param("run", id).update();
        support.audit(actor, MODULE, "RUN", id, "CREATED", input.month() + " · " + count + " staff");
        return run(org, id);
    }

    @Transactional
    public RunView adjust(OperationsActor actor, long runId, long payslipId, AdjustmentInput input) {
        long org = actor.organizationId();
        RunLock run = lockRun(org, runId, input.expectedVersion(), "DRAFT");
        long staff = db.sql("SELECT staff_user_id FROM payroll_payslips WHERE organization_id=:org AND run_id=:run AND id=:id")
                .param("org", org).param("run", runId).param("id", payslipId).query(Long.class).optional()
                .orElseThrow(() -> new ResourceNotFoundException("Payslip not found"));
        if (staff == actor.userId()) {
            throw new IllegalStateException("Someone else must adjust your own payslip");
        }
        int daysInMonth = YearMonth.from(run.periodMonth()).lengthOfMonth();
        if (input.unpaidDays().compareTo(BigDecimal.valueOf(daysInMonth)) > 0) {
            throw new IllegalArgumentException("Unpaid days cannot be more than the days in this month");
        }
        db.sql("DELETE FROM payroll_payslip_lines WHERE organization_id=:org AND payslip_id=:id AND source<>'SALARY'")
                .param("org", org).param("id", payslipId).update();
        List<PayslipLine> salary = db.sql("""
                SELECT kind,source,name,amount FROM payroll_payslip_lines WHERE organization_id=:org AND payslip_id=:id
                """).param("org", org).param("id", payslipId).query(PayslipLine.class).list();
        List<PayslipLine> all = new ArrayList<>(salary);
        BigDecimal unpaid = lineSum(salary, "EARNING").multiply(input.unpaidDays())
                .divide(BigDecimal.valueOf(daysInMonth), 2, RoundingMode.HALF_UP);
        if (unpaid.signum() > 0) {
            all.add(new PayslipLine("DEDUCTION", "UNPAID_DAYS",
                    "Unpaid leave (" + input.unpaidDays().stripTrailingZeros().toPlainString() + " days)", unpaid));
        }
        input.adjustments().forEach(item ->
                all.add(new PayslipLine(item.kind(), "ADJUSTMENT", item.name().trim(), item.amount())));
        BigDecimal gross = lineSum(all, "EARNING");
        BigDecimal deductions = lineSum(all, "DEDUCTION");
        if (deductions.compareTo(gross) > 0) {
            throw new IllegalArgumentException("Deductions cannot be more than earnings");
        }
        int position = db.sql("""
                SELECT COALESCE(MAX(position),0) FROM payroll_payslip_lines WHERE organization_id=:org AND payslip_id=:id
                """).param("org", org).param("id", payslipId).query(Integer.class).single();
        for (PayslipLine line : all.subList(salary.size(), all.size())) {
            db.sql("""
                    INSERT INTO payroll_payslip_lines(organization_id,payslip_id,position,kind,source,name,amount)
                    VALUES(:org,:id,:position,:kind,:source,:name,:amount)
                    """).param("org", org).param("id", payslipId).param("position", ++position).param("kind", line.kind())
                    .param("source", line.source()).param("name", line.name()).param("amount", line.amount()).update();
        }
        db.sql("""
                UPDATE payroll_payslips SET unpaid_days=:days,gross=:gross,deductions=:deductions,note=:note
                WHERE organization_id=:org AND id=:id
                """).param("days", input.unpaidDays()).param("gross", gross).param("deductions", deductions)
                .param("note", OperationsSupport.clean(input.note())).param("org", org).param("id", payslipId).update();
        touch(org, runId, "prepared_by_user_id=:actor", Map.of("actor", actor.userId()));
        support.audit(actor, MODULE, "RUN", runId, "PAYSLIP_ADJUSTED", "Payslip " + payslipId);
        return run(org, runId);
    }

    @Transactional
    public RunView submit(OperationsActor actor, long id, long expectedVersion) {
        lockRun(actor.organizationId(), id, expectedVersion, "DRAFT");
        touch(actor.organizationId(), id, "status='SUBMITTED',return_reason=NULL,prepared_by_user_id=:actor",
                Map.of("actor", actor.userId()));
        support.audit(actor, MODULE, "RUN", id, "SUBMITTED", null);
        return run(actor.organizationId(), id);
    }

    @Transactional
    public RunView approve(OperationsActor actor, long id, long expectedVersion) {
        RunLock run = lockRun(actor.organizationId(), id, expectedVersion, "SUBMITTED");
        if (run.preparedByUserId() == actor.userId()) {
            throw new IllegalStateException("Payroll must be approved by someone other than the person who prepared it");
        }
        touch(actor.organizationId(), id, "status='APPROVED',approved_by_user_id=:actor,approved_at=CURRENT_TIMESTAMP",
                Map.of("actor", actor.userId()));
        support.audit(actor, MODULE, "RUN", id, "APPROVED", null);
        return run(actor.organizationId(), id);
    }

    @Transactional
    public RunView returnRun(OperationsActor actor, long id, ReturnInput input) {
        lockRun(actor.organizationId(), id, input.expectedVersion(), "SUBMITTED");
        touch(actor.organizationId(), id, "status='DRAFT',return_reason=:reason", Map.of("reason", input.reason().trim()));
        support.audit(actor, MODULE, "RUN", id, "RETURNED", input.reason().trim());
        return run(actor.organizationId(), id);
    }

    /** Records that the bank transfer was made elsewhere. No money moves from this system. */
    @Transactional
    public RunView markPaid(OperationsActor actor, long id, PaidInput input) {
        long org = actor.organizationId();
        RunLock run = lockRun(org, id, input.expectedVersion(), "APPROVED");
        if (input.paidOn().isAfter(support.today(org)) || input.paidOn().isBefore(run.periodMonth())) {
            throw new IllegalArgumentException("Enter the date the salaries were paid");
        }
        touch(org, id, "status='PAID',paid_on=:paidOn,payment_reference=:reference",
                Map.of("paidOn", input.paidOn(), "reference", input.reference().trim()));
        support.audit(actor, MODULE, "RUN", id, "PAID", input.reference().trim());
        return run(org, id);
    }

    @Transactional
    public RunView cancel(OperationsActor actor, long id, ReturnInput input) {
        lockRun(actor.organizationId(), id, input.expectedVersion(), "DRAFT");
        touch(actor.organizationId(), id, "status='CANCELLED',return_reason=:reason", Map.of("reason", input.reason().trim()));
        support.audit(actor, MODULE, "RUN", id, "CANCELLED", input.reason().trim());
        return run(actor.organizationId(), id);
    }

    public List<PayslipView> myPayslips(OperationsActor actor) {
        return payslips("p.staff_user_id=:staff AND r.status='PAID' ORDER BY r.period_month DESC LIMIT 36",
                Map.of("org", actor.organizationId(), "staff", actor.userId()));
    }

    public Overview overview(long org) {
        List<SalaryView> salaries = salaries(org);
        BigDecimal net = salaries.stream().map(SalaryView::net).reduce(BigDecimal.ZERO, BigDecimal::add);
        return db.sql("""
                SELECT r.period_month,r.status,r.updated_at,
                  (SELECT COALESCE(SUM(net),0) FROM payroll_payslips p WHERE p.run_id=r.id AND p.organization_id=r.organization_id) net
                FROM payroll_runs r WHERE r.organization_id=:org AND r.status<>'CANCELLED' ORDER BY r.period_month DESC LIMIT 1
                """).param("org", org).query(LatestRun.class).optional()
                .map(run -> new Overview(salaries.size(), net, run.periodMonth(), run.status(), run.net(), run.updatedAt()))
                .orElseGet(() -> new Overview(salaries.size(), net, null, null, null, null));
    }

    private List<PayslipView> payslips(String condition, Map<String, Object> parameters) {
        List<PayslipRow> rows = db.sql("""
                SELECT p.id,r.period_month,r.status,r.paid_on,p.staff_user_id,p.staff_name,p.designation,p.unpaid_days,
                       p.gross,p.deductions,p.net,p.note
                FROM payroll_payslips p JOIN payroll_runs r ON r.id=p.run_id AND r.organization_id=p.organization_id
                WHERE p.organization_id=:org AND\s""" + condition).params(parameters).query(PayslipRow.class).list();
        if (rows.isEmpty()) {
            return List.of();
        }
        Map<Long, List<PayslipLine>> lines = db.sql("""
                SELECT payslip_id,kind,source,name,amount FROM payroll_payslip_lines
                WHERE organization_id=:org AND payslip_id IN (:ids) ORDER BY payslip_id,position
                """).param("org", parameters.get("org")).param("ids", rows.stream().map(PayslipRow::id).toList())
                .query((rs, row) -> Map.entry(rs.getLong("payslip_id"), new PayslipLine(rs.getString("kind"),
                        rs.getString("source"), rs.getString("name"), rs.getBigDecimal("amount"))))
                .list().stream().collect(groupingBy(Map.Entry::getKey, mapping(Map.Entry::getValue, toList())));
        return rows.stream().map(row -> new PayslipView(row.id(), row.periodMonth(), row.status(), row.paidOn(),
                row.staffUserId(), row.staffName(), row.designation(), row.unpaidDays(), row.gross(), row.deductions(),
                row.net(), row.note(), lines.getOrDefault(row.id(), List.of()))).toList();
    }

    private RunLock lockRun(long org, long id, long expectedVersion, String requiredStatus) {
        RunLock run = db.sql("""
                SELECT status,period_month,prepared_by_user_id,version FROM payroll_runs
                WHERE organization_id=:org AND id=:id FOR UPDATE
                """).param("org", org).param("id", id).query(RunLock.class).optional()
                .orElseThrow(() -> new ResourceNotFoundException("Payroll run not found"));
        OperationsSupport.requireVersion(run.version(), expectedVersion);
        if (!run.status().equals(requiredStatus)) {
            throw new IllegalStateException("This payroll run has moved to a different stage. Reload it and try again.");
        }
        return run;
    }

    /** Assignments are fixed text from this class; every value is bound. */
    private void touch(long org, long id, String assignments, Map<String, Object> values) {
        db.sql("UPDATE payroll_runs SET " + assignments + ",version=version+1,updated_at=CURRENT_TIMESTAMP"
                + " WHERE organization_id=:org AND id=:id").params(values).param("org", org).param("id", id).update();
    }

    private int endSalaryRow(long org, long id) {
        return db.sql("""
                UPDATE payroll_salaries SET status='ENDED',version=version+1,updated_at=CURRENT_TIMESTAMP
                WHERE organization_id=:org AND id=:id AND status='ACTIVE'
                """).param("org", org).param("id", id).update();
    }

    private static BigDecimal sum(List<Component> items, String kind) {
        return items.stream().filter(item -> item.kind().equals(kind)).map(Component::amount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private static BigDecimal lineSum(List<PayslipLine> items, String kind) {
        return items.stream().filter(item -> item.kind().equals(kind)).map(PayslipLine::amount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    record SalaryRow(long id, long staffUserId, String staffName, String designation, LocalDate effectiveFrom) {}
    record RunLock(String status, LocalDate periodMonth, long preparedByUserId, long version) {}
    record LatestRun(LocalDate periodMonth, String status, java.time.OffsetDateTime updatedAt, BigDecimal net) {}
    record PayslipRow(long id, LocalDate periodMonth, String status, LocalDate paidOn, long staffUserId, String staffName,
                      String designation, BigDecimal unpaidDays, BigDecimal gross, BigDecimal deductions, BigDecimal net,
                      String note) {}
}

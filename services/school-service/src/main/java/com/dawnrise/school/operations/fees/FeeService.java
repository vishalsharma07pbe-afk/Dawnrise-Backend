package com.dawnrise.school.operations.fees;

import com.dawnrise.school.common.dto.PageResponse;
import com.dawnrise.school.operations.common.OperationsActor;
import com.dawnrise.school.operations.common.OperationsSupport;
import com.dawnrise.school.operations.common.PeopleDirectory;
import com.dawnrise.school.operations.common.PeopleDirectory.Person;
import com.dawnrise.school.operations.fees.FeeDtos.*;
import com.dawnrise.school.school.exception.ResourceNotFoundException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

@Service
public class FeeService {
    private static final String MODULE = "FEES";
    private static final String SUMMARY = """
            SELECT i.id,i.invoice_number,i.student_user_id,i.student_name,i.class_label,s.name structure_name,
                   i.billing_period,i.issued_on,i.due_on,i.subtotal,i.concession,i.total,i.paid,
                   CASE WHEN i.status='CANCELLED' THEN 0 ELSE i.total-i.paid END balance,
                   CASE WHEN i.status='CANCELLED' THEN 'CANCELLED'
                        WHEN i.paid>=i.total THEN 'PAID'
                        WHEN i.due_on<:today THEN 'OVERDUE'
                        WHEN i.paid>0 THEN 'PARTLY_PAID'
                        ELSE 'DUE' END status,i.version
            FROM fee_invoices i JOIN fee_structures s ON s.id=i.structure_id AND s.organization_id=i.organization_id
            """;

    private final JdbcClient db;
    private final PeopleDirectory people;
    private final OperationsSupport support;

    public FeeService(JdbcClient db, PeopleDirectory people, OperationsSupport support) {
        this.db = db;
        this.people = people;
        this.support = support;
    }

    public List<StructureView> structures(long org) {
        return db.sql("SELECT id FROM fee_structures WHERE organization_id=:org ORDER BY status,LOWER(name),id")
                .param("org", org).query(Long.class).list().stream().map(id -> structure(org, id)).toList();
    }

    @Transactional
    public StructureView createStructure(OperationsActor actor, StructureInput input) {
        requireNameFree(actor.organizationId(), input.name(), 0);
        long id = db.sql("""
                INSERT INTO fee_structures(organization_id,name,description,created_by_user_id)
                VALUES(:org,:name,:description,:actor) RETURNING id
                """).param("org", actor.organizationId()).param("name", input.name().trim())
                .param("description", OperationsSupport.clean(input.description())).param("actor", actor.userId())
                .query(Long.class).single();
        saveItems(actor.organizationId(), id, input.items());
        support.audit(actor, MODULE, "STRUCTURE", id, "CREATED", input.name().trim());
        return structure(actor.organizationId(), id);
    }

    /** Invoices keep their own copy of the lines, so editing a structure never changes issued bills. */
    @Transactional
    public StructureView updateStructure(OperationsActor actor, long id, StructureInput input) {
        lockStructure(actor.organizationId(), id, input.expectedVersion());
        requireNameFree(actor.organizationId(), input.name(), id);
        db.sql("""
                UPDATE fee_structures SET name=:name,description=:description,version=version+1,updated_at=CURRENT_TIMESTAMP
                WHERE organization_id=:org AND id=:id
                """).param("org", actor.organizationId()).param("id", id).param("name", input.name().trim())
                .param("description", OperationsSupport.clean(input.description())).update();
        db.sql("DELETE FROM fee_structure_items WHERE organization_id=:org AND structure_id=:id")
                .param("org", actor.organizationId()).param("id", id).update();
        saveItems(actor.organizationId(), id, input.items());
        support.audit(actor, MODULE, "STRUCTURE", id, "UPDATED", input.name().trim());
        return structure(actor.organizationId(), id);
    }

    @Transactional
    public StructureView archiveStructure(OperationsActor actor, long id, long expectedVersion) {
        lockStructure(actor.organizationId(), id, expectedVersion);
        db.sql("""
                UPDATE fee_structures SET status='ARCHIVED',version=version+1,updated_at=CURRENT_TIMESTAMP
                WHERE organization_id=:org AND id=:id
                """).param("org", actor.organizationId()).param("id", id).update();
        support.audit(actor, MODULE, "STRUCTURE", id, "ARCHIVED", null);
        return structure(actor.organizationId(), id);
    }

    @Transactional
    public IssueResult issue(OperationsActor actor, IssueInput input) {
        boolean single = input.studentUserId() != null;
        boolean group = input.groupType() != null && input.groupId() != null;
        if (single == group) {
            throw new IllegalArgumentException("Choose either one student or one class");
        }
        long org = actor.organizationId();
        LocalDate today = support.today(org);
        if (input.dueOn().isBefore(today)) {
            throw new IllegalArgumentException("The due date cannot be in the past");
        }
        StructureView structure = structure(org, input.structureId());
        if (!structure.status().equals("ACTIVE")) {
            throw new IllegalStateException("This fee structure is archived");
        }
        String classLabel = null;
        List<Person> students;
        if (single) {
            students = List.of(people.requireStudent(org, input.studentUserId()));
        } else {
            classLabel = people.classGroups(org, actor.userId(), true).stream()
                    .filter(item -> item.type().equals(input.groupType()) && item.id() == input.groupId())
                    .map(PeopleDirectory.ClassGroup::label).findFirst()
                    .orElseThrow(() -> new IllegalArgumentException("Choose a class from the active academic year"));
            students = people.studentsInGroup(org, actor.userId(), input.groupType(), input.groupId());
            if (students.isEmpty()) {
                throw new IllegalArgumentException("This class has no active students");
            }
        }
        int issued = 0;
        for (Person student : students) {
            if (insertInvoice(actor, input, structure, classLabel, student, today)) {
                issued++;
            }
        }
        support.audit(actor, MODULE, "STRUCTURE", structure.id(), "INVOICES_ISSUED",
                "%s: %d issued, %d already issued".formatted(input.billingPeriod().trim(), issued, students.size() - issued));
        return new IssueResult(issued, students.size() - issued);
    }

    private boolean insertInvoice(OperationsActor actor, IssueInput input, StructureView structure, String classLabel,
                                  Person student, LocalDate today) {
        long org = actor.organizationId();
        boolean exists = db.sql("""
                SELECT EXISTS(SELECT 1 FROM fee_invoices WHERE organization_id=:org AND student_user_id=:student
                  AND structure_id=:structure AND LOWER(billing_period)=LOWER(:period) AND status='ISSUED')
                """).param("org", org).param("student", student.userId()).param("structure", structure.id())
                .param("period", input.billingPeriod().trim()).query(Boolean.class).single();
        if (exists) {
            return false;
        }
        Optional<Long> id = db.sql("""
                INSERT INTO fee_invoices(organization_id,invoice_number,structure_id,student_user_id,student_name,
                    class_label,billing_period,issued_on,due_on,subtotal,created_by_user_id)
                VALUES(:org,:number,:structure,:student,:name,:class,:period,:today,:due,:subtotal,:actor)
                ON CONFLICT DO NOTHING RETURNING id
                """).param("org", org).param("number", support.nextNumber(org, "INV", today.getYear()))
                .param("structure", structure.id()).param("student", student.userId())
                .param("name", student.displayName()).param("class", classLabel)
                .param("period", input.billingPeriod().trim()).param("today", today).param("due", input.dueOn())
                .param("subtotal", structure.total()).param("actor", actor.userId()).query(Long.class).optional();
        id.ifPresent(invoice -> db.sql("""
                INSERT INTO fee_invoice_lines(organization_id,invoice_id,position,name,amount)
                SELECT organization_id,:invoice,position,name,amount FROM fee_structure_items
                WHERE organization_id=:org AND structure_id=:structure
                """).param("invoice", invoice).param("org", org).param("structure", structure.id()).update());
        return id.isPresent();
    }

    public PageResponse<InvoiceSummary> invoices(long org, String status, String query, int page, int size) {
        String filter = """
                 WHERE organization_id=:org AND (:status='' OR status=:status OR (:status='OPEN' AND balance>0))
                   AND (:query='' OR POSITION(LOWER(:query) IN LOWER(student_name))>0
                        OR POSITION(LOWER(:query) IN LOWER(invoice_number))>0)
                """;
        String source = " FROM (" + SUMMARY.replace("SELECT i.id", "SELECT i.organization_id,i.id") + ") v" + filter;
        LocalDate today = support.today(org);
        long total = db.sql("SELECT COUNT(*)" + source).param("today", today).param("org", org)
                .param("status", status).param("query", query.trim()).query(Long.class).single();
        List<InvoiceSummary> rows = db.sql("SELECT *" + source + " ORDER BY due_on DESC,id DESC LIMIT :size OFFSET :offset")
                .param("today", today).param("org", org).param("status", status).param("query", query.trim())
                .param("size", size).param("offset", (long) page * size).query(InvoiceSummary.class).list();
        return OperationsSupport.page(rows, page, size, total);
    }

    public InvoiceView invoice(long org, long id) {
        InvoiceSummary summary = db.sql(SUMMARY + " WHERE i.organization_id=:org AND i.id=:id")
                .param("today", support.today(org)).param("org", org).param("id", id)
                .query(InvoiceSummary.class).optional()
                .orElseThrow(() -> new ResourceNotFoundException("Invoice not found"));
        Reasons reasons = db.sql("""
                SELECT concession_reason,cancellation_reason FROM fee_invoices WHERE organization_id=:org AND id=:id
                """).param("org", org).param("id", id).query(Reasons.class).single();
        List<FeeItem> lines = db.sql("""
                SELECT name,amount FROM fee_invoice_lines WHERE organization_id=:org AND invoice_id=:id ORDER BY position
                """).param("org", org).param("id", id).query(FeeItem.class).list();
        List<PaymentView> payments = db.sql("""
                SELECT id,receipt_number,amount,method,reference,paid_on,created_at,reversed_at,reversal_reason
                FROM fee_payments WHERE organization_id=:org AND invoice_id=:id ORDER BY id
                """).param("org", org).param("id", id).query(PaymentView.class).list();
        return new InvoiceView(summary, reasons.concessionReason(), reasons.cancellationReason(), lines, payments);
    }

    public List<InvoiceView> studentInvoices(OperationsActor actor, long student) {
        people.requireSelfOrGuardian(actor, student);
        return db.sql("""
                SELECT id FROM fee_invoices WHERE organization_id=:org AND student_user_id=:student AND status='ISSUED'
                ORDER BY due_on DESC,id DESC LIMIT 100
                """).param("org", actor.organizationId()).param("student", student).query(Long.class).list().stream()
                .map(id -> invoice(actor.organizationId(), id)).toList();
    }

    @Transactional
    public InvoiceView recordPayment(OperationsActor actor, long invoiceId, PaymentInput input) {
        long org = actor.organizationId();
        String reference = OperationsSupport.clean(input.reference());
        if (!input.method().equals("CASH") && reference == null) {
            throw new IllegalArgumentException("Enter the transaction or cheque reference for this payment");
        }
        LocalDate today = support.today(org);
        if (input.paidOn().isAfter(today)) {
            throw new IllegalArgumentException("The payment date cannot be in the future");
        }
        InvoiceLock invoice = lockInvoice(org, invoiceId);
        // Checked under the invoice lock, so a double click or network retry records one payment only.
        Optional<PriorPayment> earlier = db.sql("""
                SELECT invoice_id,amount,method FROM fee_payments WHERE organization_id=:org AND idempotency_key=:key
                """).param("org", org).param("key", input.idempotencyKey()).query(PriorPayment.class).optional();
        if (earlier.isPresent()) {
            PriorPayment prior = earlier.get();
            if (prior.invoiceId() == invoiceId && prior.amount().compareTo(input.amount()) == 0
                    && prior.method().equals(input.method())) {
                return invoice(org, invoiceId);
            }
            throw new IllegalStateException("This payment request was already used for a different payment");
        }
        if (!invoice.status().equals("ISSUED")) {
            throw new IllegalStateException("This invoice was cancelled");
        }
        BigDecimal balance = invoice.total().subtract(invoice.paid());
        if (input.amount().compareTo(balance) > 0) {
            throw new IllegalArgumentException("The payment is more than the balance of " + balance.toPlainString());
        }
        String receipt = support.nextNumber(org, "RCT", today.getYear());
        long payment = db.sql("""
                INSERT INTO fee_payments(organization_id,invoice_id,receipt_number,idempotency_key,amount,method,
                    reference,paid_on,received_by_user_id)
                VALUES(:org,:invoice,:receipt,:key,:amount,:method,:reference,:paidOn,:actor) RETURNING id
                """).param("org", org).param("invoice", invoiceId).param("receipt", receipt)
                .param("key", input.idempotencyKey()).param("amount", input.amount()).param("method", input.method())
                .param("reference", reference).param("paidOn", input.paidOn()).param("actor", actor.userId())
                .query(Long.class).single();
        changePaid(org, invoiceId, input.amount());
        support.audit(actor, MODULE, "INVOICE", invoiceId, "PAYMENT_RECORDED",
                receipt + " · " + input.amount().toPlainString() + " · payment " + payment);
        return invoice(org, invoiceId);
    }

    @Transactional
    public InvoiceView reversePayment(OperationsActor actor, long invoiceId, long paymentId, ReversalInput input) {
        long org = actor.organizationId();
        lockInvoice(org, invoiceId);
        BigDecimal amount = db.sql("""
                UPDATE fee_payments SET reversed_at=CURRENT_TIMESTAMP,reversed_by_user_id=:actor,reversal_reason=:reason
                WHERE organization_id=:org AND invoice_id=:invoice AND id=:id AND reversed_at IS NULL RETURNING amount
                """).param("actor", actor.userId()).param("reason", input.reason().trim()).param("org", org)
                .param("invoice", invoiceId).param("id", paymentId).query(BigDecimal.class).optional()
                .orElseThrow(() -> new IllegalStateException("This payment was not found or is already reversed"));
        changePaid(org, invoiceId, amount.negate());
        support.audit(actor, MODULE, "INVOICE", invoiceId, "PAYMENT_REVERSED",
                "Payment " + paymentId + " · " + input.reason().trim());
        return invoice(org, invoiceId);
    }

    @Transactional
    public InvoiceView setConcession(OperationsActor actor, long id, ConcessionInput input) {
        InvoiceLock invoice = lockInvoice(actor.organizationId(), id);
        OperationsSupport.requireVersion(invoice.version(), input.expectedVersion());
        if (!invoice.status().equals("ISSUED")) {
            throw new IllegalStateException("This invoice was cancelled");
        }
        String reason = OperationsSupport.clean(input.reason());
        if (input.amount().signum() > 0 && reason == null) {
            throw new IllegalArgumentException("Give a reason for the concession");
        }
        if (input.amount().compareTo(invoice.subtotal().subtract(invoice.paid())) > 0) {
            throw new IllegalArgumentException("The concession is more than the unpaid part of this invoice");
        }
        db.sql("""
                UPDATE fee_invoices SET concession=:amount,concession_reason=:reason,version=version+1,
                    updated_at=CURRENT_TIMESTAMP WHERE organization_id=:org AND id=:id
                """).param("amount", input.amount()).param("reason", input.amount().signum() == 0 ? null : reason)
                .param("org", actor.organizationId()).param("id", id).update();
        support.audit(actor, MODULE, "INVOICE", id, "CONCESSION_SET", input.amount().toPlainString()
                + (reason == null ? "" : " · " + reason));
        return invoice(actor.organizationId(), id);
    }

    @Transactional
    public InvoiceView cancelInvoice(OperationsActor actor, long id, ReasonInput input) {
        InvoiceLock invoice = lockInvoice(actor.organizationId(), id);
        OperationsSupport.requireVersion(invoice.version(), input.expectedVersion());
        if (!invoice.status().equals("ISSUED")) {
            throw new IllegalStateException("This invoice was already cancelled");
        }
        if (invoice.paid().signum() > 0) {
            throw new IllegalStateException("Reverse the payments on this invoice before cancelling it");
        }
        db.sql("""
                UPDATE fee_invoices SET status='CANCELLED',cancellation_reason=:reason,version=version+1,
                    updated_at=CURRENT_TIMESTAMP WHERE organization_id=:org AND id=:id
                """).param("reason", input.reason().trim()).param("org", actor.organizationId()).param("id", id).update();
        support.audit(actor, MODULE, "INVOICE", id, "CANCELLED", input.reason().trim());
        return invoice(actor.organizationId(), id);
    }

    public Overview overview(long org) {
        LocalDate today = support.today(org);
        LocalDate month = today.withDayOfMonth(1);
        Collected day = collected(org, today, today);
        Collected thisMonth = collected(org, month, today);
        Outstanding open = db.sql("""
                SELECT COALESCE(SUM(total-paid),0) amount,COUNT(*) invoices,
                       COALESCE(SUM(total-paid) FILTER(WHERE due_on<:today),0) overdue,
                       COUNT(*) FILTER(WHERE due_on<:today) overdue_invoices
                FROM fee_invoices WHERE organization_id=:org AND status='ISSUED' AND paid<total
                """).param("today", today).param("org", org).query(Outstanding.class).single();
        // Pending is what is still unpaid on invoices that fell due in that month.
        List<MonthTotal> months = db.sql("""
                SELECT TO_CHAR(m.month,'YYYY-MM') "month",
                  (SELECT COALESCE(SUM(p.amount),0) FROM fee_payments p WHERE p.organization_id=:org
                     AND p.reversed_at IS NULL AND p.paid_on>=m.month AND p.paid_on<m.month+INTERVAL '1 month') collected,
                  (SELECT COALESCE(SUM(i.total-i.paid),0) FROM fee_invoices i WHERE i.organization_id=:org
                     AND i.status='ISSUED' AND i.due_on>=m.month AND i.due_on<m.month+INTERVAL '1 month') pending
                FROM GENERATE_SERIES(CAST(:month AS DATE)-INTERVAL '5 months',CAST(:month AS DATE),INTERVAL '1 month') m(month)
                ORDER BY m.month
                """).param("org", org).param("month", month).query(MonthTotal.class).list();
        List<MethodTotal> methods = db.sql("""
                SELECT method,SUM(amount) amount FROM fee_payments WHERE organization_id=:org AND reversed_at IS NULL
                  AND paid_on>=:month GROUP BY method ORDER BY amount DESC,method
                """).param("org", org).param("month", month).query(MethodTotal.class).list();
        List<RecentPayment> recent = db.sql("""
                SELECT p.receipt_number,i.student_name,i.billing_period,p.amount,p.method,p.paid_on
                FROM fee_payments p JOIN fee_invoices i ON i.id=p.invoice_id AND i.organization_id=p.organization_id
                WHERE p.organization_id=:org AND p.reversed_at IS NULL ORDER BY p.id DESC LIMIT 10
                """).param("org", org).query(RecentPayment.class).list();
        return new Overview(day.amount(), day.payments(), thisMonth.amount(), open.amount(), open.invoices(),
                open.overdue(), open.overdueInvoices(), months, methods, recent);
    }

    private Collected collected(long org, LocalDate from, LocalDate to) {
        return db.sql("""
                SELECT COALESCE(SUM(amount),0) amount,COUNT(*) payments FROM fee_payments
                WHERE organization_id=:org AND reversed_at IS NULL AND paid_on BETWEEN :from AND :to
                """).param("org", org).param("from", from).param("to", to).query(Collected.class).single();
    }

    private StructureView structure(long org, long id) {
        List<FeeItem> items = db.sql("""
                SELECT name,amount FROM fee_structure_items WHERE organization_id=:org AND structure_id=:id ORDER BY position
                """).param("org", org).param("id", id).query(FeeItem.class).list();
        BigDecimal total = items.stream().map(FeeItem::amount).reduce(BigDecimal.ZERO, BigDecimal::add);
        return db.sql("SELECT id,name,description,status,version FROM fee_structures WHERE organization_id=:org AND id=:id")
                .param("org", org).param("id", id)
                .query((rs, row) -> new StructureView(rs.getLong("id"), rs.getString("name"), rs.getString("description"),
                        rs.getString("status"), total, rs.getLong("version"), items)).optional()
                .orElseThrow(() -> new ResourceNotFoundException("Fee structure not found"));
    }

    private void saveItems(long org, long structure, List<FeeItem> items) {
        for (int index = 0; index < items.size(); index++) {
            db.sql("""
                    INSERT INTO fee_structure_items(organization_id,structure_id,position,name,amount)
                    VALUES(:org,:structure,:position,:name,:amount)
                    """).param("org", org).param("structure", structure).param("position", index + 1)
                    .param("name", items.get(index).name().trim()).param("amount", items.get(index).amount()).update();
        }
    }

    private void requireNameFree(long org, String name, long exceptId) {
        boolean taken = db.sql("""
                SELECT EXISTS(SELECT 1 FROM fee_structures WHERE organization_id=:org AND status='ACTIVE'
                  AND LOWER(name)=LOWER(:name) AND id<>:id)
                """).param("org", org).param("name", name.trim()).param("id", exceptId).query(Boolean.class).single();
        if (taken) {
            throw new IllegalStateException("An active fee structure already has this name");
        }
    }

    private void lockStructure(long org, long id, Long expectedVersion) {
        if (expectedVersion == null) {
            throw new IllegalArgumentException("The current version is required");
        }
        StructureLock current = db.sql("""
                SELECT status,version FROM fee_structures WHERE organization_id=:org AND id=:id FOR UPDATE
                """).param("org", org).param("id", id).query(StructureLock.class).optional()
                .orElseThrow(() -> new ResourceNotFoundException("Fee structure not found"));
        OperationsSupport.requireVersion(current.version(), expectedVersion);
        if (!current.status().equals("ACTIVE")) {
            throw new IllegalStateException("This fee structure is archived");
        }
    }

    private InvoiceLock lockInvoice(long org, long id) {
        return db.sql("""
                SELECT status,subtotal,total,paid,version FROM fee_invoices WHERE organization_id=:org AND id=:id FOR UPDATE
                """).param("org", org).param("id", id).query(InvoiceLock.class).optional()
                .orElseThrow(() -> new ResourceNotFoundException("Invoice not found"));
    }

    private void changePaid(long org, long id, BigDecimal amount) {
        db.sql("""
                UPDATE fee_invoices SET paid=paid+:amount,version=version+1,updated_at=CURRENT_TIMESTAMP
                WHERE organization_id=:org AND id=:id
                """).param("amount", amount).param("org", org).param("id", id).update();
    }

    record StructureLock(String status, long version) {}
    record InvoiceLock(String status, BigDecimal subtotal, BigDecimal total, BigDecimal paid, long version) {}
    record PriorPayment(long invoiceId, BigDecimal amount, String method) {}
    record Reasons(String concessionReason, String cancellationReason) {}
    record Collected(BigDecimal amount, long payments) {}
    record Outstanding(BigDecimal amount, long invoices, BigDecimal overdue, long overdueInvoices) {}
}

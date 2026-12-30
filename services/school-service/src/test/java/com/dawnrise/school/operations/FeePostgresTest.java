package com.dawnrise.school.operations;

import com.dawnrise.school.operations.common.OperationsActor;
import com.dawnrise.school.operations.common.PeopleDirectory.ClassGroup;
import com.dawnrise.school.operations.common.PeopleDirectory.Person;
import com.dawnrise.school.operations.fees.FeeDtos.*;
import com.dawnrise.school.operations.fees.FeeService;
import com.dawnrise.school.school.exception.ResourceNotFoundException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.OptimisticLockingFailureException;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

class FeePostgresTest extends OperationsPostgresSupport {
    private final LocalDate today = LocalDate.now(ZoneId.of("Asia/Kolkata"));
    private FeeService fees;
    private StructureView structure;

    @BeforeEach
    void prepare() {
        fees = bean(FeeService.class);
        structure = fees.createStructure(ACTOR, new StructureInput("Grade 8 term fee", null,
                List.of(new FeeItem("Tuition", money("1000.50")), new FeeItem("Lab", money("199.50"))), null));
    }

    @Test
    void issuingToAClassIsSafeToRepeatAndNumbersEachInvoice() {
        when(people.classGroups(1, 50, true)).thenReturn(List.of(new ClassGroup("GRADE", 8, "Grade 8")));
        when(people.studentsInGroup(1, 50, "GRADE", 8)).thenReturn(List.of(new Person(100, "Student 100", "s100"),
                new Person(101, "Student 101", "s101")));
        IssueInput input = new IssueInput(structure.id(), null, "GRADE", 8L, "Term 1", today.plusDays(10));

        assertThat(fees.issue(ACTOR, input)).isEqualTo(new IssueResult(2, 0));
        assertThat(fees.issue(ACTOR, input)).isEqualTo(new IssueResult(0, 2));
        var page = fees.invoices(1, "OPEN", "", 0, 20);
        assertThat(page.totalElements()).isEqualTo(2);
        assertThat(page.content()).extracting(InvoiceSummary::invoiceNumber).doesNotHaveDuplicates()
                .allMatch(number -> number.startsWith("INV-" + today.getYear() + "-"));
        assertThat(page.content()).allSatisfy(item -> assertThat(item.total()).isEqualByComparingTo("1200"));
        assertThat(fees.invoices(2, "", "", 0, 20).content()).isEmpty();
    }

    @Test
    void paymentsCannotExceedTheBalanceAndRetriesRecordOnce() {
        long invoice = invoice();
        PaymentInput payment = payment("700");
        fees.recordPayment(ACTOR, invoice, payment);
        InvoiceView retried = fees.recordPayment(ACTOR, invoice, payment);

        assertThat(retried.payments()).hasSize(1);
        assertThat(retried.invoice().status()).isEqualTo("PARTLY_PAID");
        assertThat(retried.invoice().balance()).isEqualByComparingTo("500");
        assertThatThrownBy(() -> fees.recordPayment(ACTOR, invoice, payment("500.01")))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("balance");
        assertThatThrownBy(() -> fees.recordPayment(ACTOR, invoice,
                new PaymentInput(payment.idempotencyKey(), money("1"), "CASH", null, today)))
                .isInstanceOf(IllegalStateException.class);
        assertThat(fees.recordPayment(ACTOR, invoice, payment("500")).invoice().status()).isEqualTo("PAID");
        assertThat(fees.overview(1).collectedToday()).isEqualByComparingTo("1200");
        assertThat(fees.overview(1).outstanding()).isEqualByComparingTo("0");
    }

    @Test
    void simultaneousFullPaymentsAreAcceptedOnlyOnce() throws Exception {
        long invoice = invoice();
        assertThat(race(6, () -> fees.recordPayment(ACTOR, invoice, payment("1200")))).isEqualTo(1);
        PaymentInput same = payment("1200");
        long second = invoice("Term 2");
        assertThat(race(6, () -> fees.recordPayment(ACTOR, second, same))).isEqualTo(6);
        assertThat(fees.invoice(1, second).payments()).hasSize(1);
    }

    @Test
    void reversalRestoresTheBalanceAndReceiptsStayImmutable() {
        long invoice = invoice();
        long payment = fees.recordPayment(ACTOR, invoice, payment("1200")).payments().getFirst().id();
        assertThatThrownBy(() -> fees.cancelInvoice(ACTOR, invoice, new ReasonInput("Left", version(invoice))))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("Reverse");

        InvoiceView reversed = fees.reversePayment(ACTOR, invoice, payment, new ReversalInput("Cheque bounced"));
        assertThat(reversed.invoice().balance()).isEqualByComparingTo("1200");
        assertThat(reversed.payments().getFirst().reversedAt()).isNotNull();
        assertThatThrownBy(() -> fees.reversePayment(ACTOR, invoice, payment, new ReversalInput("Again")))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> jdbc.update("UPDATE fee_payments SET amount=1 WHERE id=?", payment));
        assertThatThrownBy(() -> jdbc.update("DELETE FROM fee_payments WHERE id=?", payment));
        assertThat(fees.overview(1).collectedToday()).isEqualByComparingTo("0");

        fees.cancelInvoice(ACTOR, invoice, new ReasonInput("Student left", version(invoice)));
        assertThat(fees.invoice(1, invoice).invoice().status()).isEqualTo("CANCELLED");
        assertThat(invoice()).isNotEqualTo(invoice);
    }

    @Test
    void concessionsNeedAReasonAndTheCurrentVersion() {
        long invoice = invoice();
        long version = version(invoice);
        assertThatThrownBy(() -> fees.setConcession(ACTOR, invoice, new ConcessionInput(money("100"), " ", version)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(fees.setConcession(ACTOR, invoice, new ConcessionInput(money("200"), "Sibling", version))
                .invoice().total()).isEqualByComparingTo("1000");
        assertThatThrownBy(() -> fees.setConcession(ACTOR, invoice, new ConcessionInput(money("0"), null, version)))
                .isInstanceOf(OptimisticLockingFailureException.class);
    }

    @Test
    void otherSchoolsAndUnrelatedFamiliesCannotSeeAnInvoice() {
        long invoice = invoice();
        assertThatThrownBy(() -> fees.invoice(2, invoice)).isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> fees.recordPayment(OTHER_SCHOOL, invoice, payment("1")))
                .isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> fees.studentInvoices(new OperationsActor(1, 901, List.of()), 100))
                .isInstanceOf(ResourceNotFoundException.class);
        assertThat(fees.studentInvoices(new OperationsActor(1, GUARDIAN, List.of()), 100)).hasSize(1);
    }

    @Test
    void editingAStructureLeavesIssuedInvoicesUnchanged() {
        long invoice = invoice();
        fees.updateStructure(ACTOR, structure.id(), new StructureInput("Grade 8 term fee", null,
                List.of(new FeeItem("Tuition", money("5000"))), structure.version()));
        assertThat(fees.invoice(1, invoice).lines()).hasSize(2);
        assertThat(fees.invoice(1, invoice).invoice().total()).isEqualByComparingTo("1200");
    }

    private long invoice() { return invoice("Term 1"); }

    private long invoice(String period) {
        fees.issue(ACTOR, new IssueInput(structure.id(), 100L, null, null, period, today.plusDays(10)));
        return jdbc.queryForObject("SELECT MAX(id) FROM fee_invoices WHERE billing_period=?", Long.class, period);
    }

    private long version(long invoice) { return fees.invoice(1, invoice).invoice().version(); }
    private PaymentInput payment(String amount) { return new PaymentInput(UUID.randomUUID(), money(amount), "CASH", null, today); }
    private static BigDecimal money(String value) { return new BigDecimal(value); }
}

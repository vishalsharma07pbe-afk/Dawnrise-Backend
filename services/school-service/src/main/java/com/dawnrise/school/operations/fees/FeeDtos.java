package com.dawnrise.school.operations.fees;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

public final class FeeDtos {
    private FeeDtos() {}

    public record FeeItem(@NotBlank @Size(max = 120) String name,
                          @NotNull @DecimalMin("0.01") @Digits(integer = 8, fraction = 2) BigDecimal amount) {}

    public record StructureInput(@NotBlank @Size(max = 120) String name, @Size(max = 500) String description,
                                 @NotEmpty @Size(max = 30) List<@NotNull @Valid FeeItem> items, Long expectedVersion) {}

    public record StructureView(long id, String name, String description, String status, BigDecimal total, long version,
                                List<FeeItem> items) {}

    /** Exactly one of studentUserId or groupType with groupId. */
    public record IssueInput(@Positive long structureId, Long studentUserId,
                             @Pattern(regexp = "GRADE|SECTION") String groupType, Long groupId,
                             @NotBlank @Size(max = 60) String billingPeriod, @NotNull LocalDate dueOn) {}

    public record IssueResult(int issued, int alreadyIssued) {}

    public record InvoiceSummary(long id, String invoiceNumber, long studentUserId, String studentName, String classLabel,
                                 String structureName, String billingPeriod, LocalDate issuedOn, LocalDate dueOn,
                                 BigDecimal subtotal, BigDecimal concession, BigDecimal total, BigDecimal paid,
                                 BigDecimal balance, String status, long version) {}

    public record InvoiceView(InvoiceSummary invoice, String concessionReason, String cancellationReason,
                              List<FeeItem> lines, List<PaymentView> payments) {}

    public record PaymentView(long id, String receiptNumber, BigDecimal amount, String method, String reference,
                              LocalDate paidOn, OffsetDateTime createdAt, OffsetDateTime reversedAt,
                              String reversalReason) {}

    public record PaymentInput(@NotNull UUID idempotencyKey,
                               @NotNull @DecimalMin("0.01") @Digits(integer = 8, fraction = 2) BigDecimal amount,
                               @NotNull @Pattern(regexp = "CASH|UPI|CARD|BANK_TRANSFER|CHEQUE") String method,
                               @Size(max = 120) String reference, @NotNull LocalDate paidOn) {}

    public record ConcessionInput(@NotNull @DecimalMin("0.00") @Digits(integer = 8, fraction = 2) BigDecimal amount,
                                  @Size(max = 500) String reason, long expectedVersion) {}

    public record ReasonInput(@NotBlank @Size(max = 500) String reason, long expectedVersion) {}

    public record ReversalInput(@NotBlank @Size(max = 500) String reason) {}

    public record MonthTotal(String month, BigDecimal collected, BigDecimal pending) {}

    public record MethodTotal(String method, BigDecimal amount) {}

    public record RecentPayment(String receiptNumber, String studentName, String billingPeriod, BigDecimal amount,
                                String method, LocalDate paidOn) {}

    public record Overview(BigDecimal collectedToday, long paymentsToday, BigDecimal collectedThisMonth,
                           BigDecimal outstanding, long openInvoices, BigDecimal overdue, long overdueInvoices,
                           List<MonthTotal> months, List<MethodTotal> methods, List<RecentPayment> recentPayments) {}
}

package com.dawnrise.school.operations.payroll;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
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

public final class PayrollDtos {
    private PayrollDtos() {}

    public record Component(@NotNull @Pattern(regexp = "EARNING|DEDUCTION") String kind,
                            @NotBlank @Size(max = 120) String name,
                            @NotNull @DecimalMin("0.01") @Digits(integer = 8, fraction = 2) BigDecimal amount) {}

    /** Replaces the person's active salary. expectedSalaryId is the one on screen, or null when there is none. */
    public record SalaryInput(@Positive long staffUserId, @Size(max = 120) String designation,
                              @NotNull LocalDate effectiveFrom, @NotEmpty @Size(max = 30) List<@NotNull @Valid Component> components,
                              Long expectedSalaryId) {}

    public record SalaryView(long id, long staffUserId, String staffName, String designation, LocalDate effectiveFrom,
                             BigDecimal gross, BigDecimal deductions, BigDecimal net, List<Component> components) {}

    public record RunInput(@NotNull @Pattern(regexp = "\\d{4}-(0[1-9]|1[0-2])") String month) {}

    public record RunSummary(long id, LocalDate periodMonth, String status, long preparedByUserId, Long approvedByUserId,
                             LocalDate paidOn, String paymentReference, String returnReason, long staffCount,
                             BigDecimal gross, BigDecimal deductions, BigDecimal net, long version) {}

    public record PayslipLine(String kind, String source, String name, BigDecimal amount) {}

    public record PayslipView(long id, LocalDate periodMonth, String status, LocalDate paidOn, long staffUserId,
                              String staffName, String designation, BigDecimal unpaidDays, BigDecimal gross,
                              BigDecimal deductions, BigDecimal net, String note, List<PayslipLine> lines) {}

    public record RunView(RunSummary run, List<PayslipView> payslips) {}

    public record AdjustmentInput(@NotNull @DecimalMin("0") @DecimalMax("31") @Digits(integer = 2, fraction = 1)
                                  BigDecimal unpaidDays, @NotNull @Size(max = 10) List<@NotNull @Valid Component> adjustments,
                                  @Size(max = 500) String note, long expectedVersion) {}

    public record VersionInput(long expectedVersion) {}

    public record ReturnInput(@NotBlank @Size(max = 500) String reason, long expectedVersion) {}

    public record PaidInput(@NotNull LocalDate paidOn, @NotBlank @Size(max = 120) String reference, long expectedVersion) {}

    public record Overview(long staffWithSalary, BigDecimal monthlyNet, LocalDate latestMonth, String latestStatus,
                           BigDecimal latestNet, OffsetDateTime latestUpdatedAt) {}
}

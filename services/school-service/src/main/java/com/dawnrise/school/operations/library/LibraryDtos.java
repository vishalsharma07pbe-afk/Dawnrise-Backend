package com.dawnrise.school.operations.library;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.LocalDate;

public final class LibraryDtos {
    private LibraryDtos() {}

    public record BookInput(@NotBlank @Size(max = 255) String title, @NotBlank @Size(max = 255) String author,
                            @Pattern(regexp = "[0-9Xx -]{0,20}", message = "Enter a valid ISBN") String isbn,
                            @Size(max = 80) String category, @Size(max = 40) String shelf, @Min(0) @Max(10000) int copies,
                            Long expectedVersion) {}

    public record BookView(long id, String title, String author, String isbn, String category, String shelf, int copies,
                           int available, long version) {}

    public record LoanInput(@Positive long bookId, @Positive long borrowerUserId) {}

    public record LoanView(long id, long bookId, String title, String author, long borrowerUserId, String borrowerName,
                           LocalDate issuedOn, LocalDate dueOn, LocalDate returnedOn, int renewals, boolean overdue,
                           BigDecimal fine, String fineSettledAs, long version) {}

    public record LoanAction(long expectedVersion) {}

    public record FineInput(@NotNull @Pattern(regexp = "PAID|WAIVED") String settledAs, long expectedVersion) {}

    public record SettingsView(int loanDays, int maxLoans, int maxRenewals, BigDecimal finePerDay, long version) {}

    public record SettingsInput(@Min(1) @Max(365) int loanDays, @Min(1) @Max(50) int maxLoans, @Min(0) @Max(20) int maxRenewals,
                                @NotNull @DecimalMin("0") @Digits(integer = 6, fraction = 2) BigDecimal finePerDay,
                                long expectedVersion) {}

    public record Overview(long titles, long copies, long issued, long overdue, long dueToday, long returnedToday,
                           BigDecimal unpaidFines) {}
}

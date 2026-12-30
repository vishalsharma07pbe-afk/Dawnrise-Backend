package com.dawnrise.school.operations.departments;

import com.dawnrise.school.operations.inventory.InventoryDtos.ItemView;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.util.List;

public final class DepartmentDtos {
    private DepartmentDtos() {}

    /** Each department keeps its stock under one inventory category. */
    public enum Department {
        SPORTS("SPORTS"), SCIENCE_LAB("LABORATORY"), COMPUTER_LAB("IT"), MUSIC("MUSIC"), MAINTENANCE("MAINTENANCE"),
        HOUSEKEEPING("CLEANING");

        final String stockCategory;

        Department(String stockCategory) {
            this.stockCategory = stockCategory;
        }

        String permission() {
            return name() + "_DEPARTMENT_MANAGE";
        }
    }

    public record RequestInput(@NotBlank @Size(max = 160) String title, @Size(max = 1000) String details,
                               @NotBlank @Size(max = 120) String location,
                               @NotNull @Pattern(regexp = "NORMAL|HIGH|URGENT") String priority) {}

    public record ProgressInput(@NotNull @Pattern(regexp = "OPEN|IN_PROGRESS|RESOLVED|CANCELLED") String status,
                                @Size(max = 120) String assignedTo, @Size(max = 500) String outcome,
                                long expectedVersion) {}

    public record RequestView(long id, String department, String title, String details, String location, String priority,
                              String status, String assignedTo, String outcome, long raisedByUserId,
                              OffsetDateTime createdAt, OffsetDateTime closedAt, long version) {}

    public record SessionInput(@NotBlank @Size(max = 160) String title, @NotBlank @Size(max = 120) String place,
                               @Size(max = 120) String ledBy, @NotNull LocalDate sessionDate, @NotNull LocalTime startsAt,
                               @NotNull LocalTime endsAt, @Size(max = 500) String note, Long expectedVersion) {}

    public record SessionStatusInput(@NotNull @Pattern(regexp = "COMPLETED|CANCELLED") String status,
                                     @Size(max = 500) String note, long expectedVersion) {}

    public record SessionView(long id, String department, String title, String place, String ledBy, LocalDate sessionDate,
                              LocalTime startsAt, LocalTime endsAt, String status, String note, long version) {}

    public record Overview(long open, long urgent, long inProgress, long resolvedThisMonth, long sessionsToday,
                           List<RequestView> waiting, List<SessionView> upcoming, List<ItemView> stockAlerts) {}
}

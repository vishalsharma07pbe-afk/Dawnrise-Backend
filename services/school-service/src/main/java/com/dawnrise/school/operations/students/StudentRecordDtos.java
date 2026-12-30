package com.dawnrise.school.operations.students;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;
import java.time.OffsetDateTime;

public final class StudentRecordDtos {
    private StudentRecordDtos() {}

    public record RecordInput(@Positive long studentUserId,
                              @NotNull @Pattern(regexp = "APPRECIATION|ACHIEVEMENT|CONCERN|DISCIPLINE") String kind,
                              @NotBlank @Size(max = 160) String title, @Size(max = 1000) String details,
                              @NotNull LocalDate occurredOn, boolean sharedWithFamily) {}

    /** CLOSED ends a discipline case; WITHDRAWN takes back a mistaken entry. */
    public record OutcomeInput(@NotNull @Pattern(regexp = "CLOSED|WITHDRAWN") String status,
                               @NotBlank @Size(max = 1000) String outcome, long expectedVersion) {}

    public record RecordView(long id, long studentUserId, String studentName, String kind, String title, String details,
                             LocalDate occurredOn, boolean sharedWithFamily, String status, String outcome,
                             long recordedByUserId, OffsetDateTime createdAt, long version) {}

    /** What a student or guardian sees: only shared entries, without internal notes. */
    public record FamilyRecord(long id, String kind, String title, String details, LocalDate occurredOn, String status) {}

    public record Overview(long openDiscipline, long closedThisMonth, long concernsThisMonth, long appreciationsThisMonth,
                           long achievementsThisMonth, long openFamilyConcerns) {}

    public record ConcernInput(@NotNull @Pattern(regexp = "COMPLAINT|QUESTION|FEEDBACK") String kind,
                               @NotBlank @Size(max = 160) String subject, @NotBlank @Size(max = 2000) String message) {}

    public record ReplyInput(@NotBlank @Size(max = 2000) String reply, long expectedVersion) {}

    public record ConcernView(long id, String kind, String subject, String message, String raisedByName, String status,
                              String reply, OffsetDateTime repliedAt, OffsetDateTime createdAt, long version) {}
}

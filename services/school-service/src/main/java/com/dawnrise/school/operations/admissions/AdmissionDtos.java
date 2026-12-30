package com.dawnrise.school.operations.admissions;

import com.dawnrise.school.operations.common.OperationsSupport.AuditEntry;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Past;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;

public final class AdmissionDtos {
    private AdmissionDtos() {}

    public record ApplicationInput(@NotBlank @Size(max = 255) String applicantName, @NotNull @Past LocalDate dateOfBirth,
                                   @Pattern(regexp = "FEMALE|MALE|OTHER") String gender,
                                   @NotBlank @Size(max = 80) String gradeApplied,
                                   @NotBlank @Size(max = 20) String admissionSession,
                                   @NotBlank @Size(max = 255) String guardianName,
                                   @NotBlank @Pattern(regexp = "\\+?[0-9 ()-]{7,20}", message = "Enter a valid phone number")
                                   String guardianPhone,
                                   @Email @Size(max = 255) String guardianEmail,
                                   @Size(max = 255) String previousSchool,
                                   @NotNull @Pattern(regexp = "WALK_IN|PHONE|WEBSITE|REFERRAL|EVENT|OTHER") String source,
                                   LocalDate followUpOn, @Size(max = 2000) String notes, Long expectedVersion) {}

    public record StatusInput(@NotNull @Pattern(regexp = "ENQUIRY|APPLIED|UNDER_REVIEW|OFFERED|CONFIRMED|REJECTED|WITHDRAWN")
                              String status, @Size(max = 500) String reason, long expectedVersion) {}

    public record StudentLinkInput(@Positive long studentUserId, long expectedVersion) {}

    public record ApplicationView(long id, String applicationNumber, String applicantName, LocalDate dateOfBirth,
                                  String gender, String gradeApplied, String admissionSession, String guardianName,
                                  String guardianPhone, String guardianEmail, String previousSchool, String source,
                                  String status, LocalDate followUpOn, String notes, Long studentUserId,
                                  LocalDate confirmedOn, OffsetDateTime createdAt, long version) {}

    public record ApplicationDetail(ApplicationView application, List<String> nextStatuses, List<AuditEntry> history) {}

    public record GradeTotal(String className, long applications, long confirmed) {}

    public record MonthTotal(String month, long admissions) {}

    /** Applications exclude records that are still only enquiries. */
    public record Overview(long totalEnquiries, long totalApplications, long underReview, long confirmedAdmissions,
                           long rejectedApplications, BigDecimal conversionRate, long followUpsDue,
                           List<GradeTotal> classDistribution, List<MonthTotal> months) {}
}

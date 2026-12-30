package com.dawnrise.identity.platform.user.dto;

import com.dawnrise.identity.platform.user.enums.PlatformEmploymentType;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;

public record PlatformEmploymentRequest(
        @NotBlank(message = "Employee ID is required")
        @Size(max = 40, message = "Employee ID cannot exceed 40 characters")
        @Pattern(
                regexp = "^[A-Za-z0-9_-]+$",
                message = "Employee ID can contain only letters, numbers, hyphens and underscores"
        )
        String employeeCode,

        @NotBlank(message = "Department is required")
        @Size(max = 100, message = "Department cannot exceed 100 characters")
        String department,

        @NotBlank(message = "Designation is required")
        @Size(max = 100, message = "Designation cannot exceed 100 characters")
        String designation,

        @Size(max = 200, message = "Reporting manager cannot exceed 200 characters")
        String managerName,

        @NotNull(message = "Joining date is required")
        LocalDate joiningDate,

        @NotNull(message = "Employment type is required")
        PlatformEmploymentType employmentType,

        @NotBlank(message = "Work location is required")
        @Size(max = 150, message = "Work location cannot exceed 150 characters")
        String workLocation
) {
}

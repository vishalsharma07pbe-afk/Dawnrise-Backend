package com.dawnrise.identity.platform.user.dto;

import com.dawnrise.identity.platform.user.enums.PlatformEmploymentType;

import java.time.LocalDate;

public record PlatformEmploymentResponse(
        String employeeCode,
        String department,
        String designation,
        String managerName,
        LocalDate joiningDate,
        PlatformEmploymentType employmentType,
        String workLocation
) {
}

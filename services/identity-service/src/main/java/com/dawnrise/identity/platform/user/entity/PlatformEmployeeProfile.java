package com.dawnrise.identity.platform.user.entity;

import com.dawnrise.identity.platform.user.enums.PlatformEmploymentType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.PostLoad;
import jakarta.persistence.PostPersist;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;
import org.springframework.data.domain.Persistable;

import java.time.LocalDate;
import java.time.OffsetDateTime;

/** Employment details of a Dawnrise employee; the key is the platform user's ID. */
@Entity
@Table(name = "platform_employee_profiles")
public class PlatformEmployeeProfile implements Persistable<Long> {

    @Id
    @Column(name = "platform_user_id")
    private Long platformUserId;

    @Column(name = "employee_code", nullable = false, length = 40)
    private String employeeCode;

    @Column(nullable = false, length = 100)
    private String department;

    @Column(nullable = false, length = 100)
    private String designation;

    @Column(name = "manager_name", length = 200)
    private String managerName;

    @Column(name = "joining_date", nullable = false)
    private LocalDate joiningDate;

    @Enumerated(EnumType.STRING)
    @Column(name = "employment_type", nullable = false, length = 30)
    private PlatformEmploymentType employmentType;

    @Column(name = "work_location", nullable = false, length = 150)
    private String workLocation;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt;

    // The ID is assigned, so Spring Data needs to be told when to insert.
    @Transient
    private boolean newProfile = true;

    protected PlatformEmployeeProfile() {
    }

    public PlatformEmployeeProfile(
            Long platformUserId,
            String employeeCode,
            String department,
            String designation,
            String managerName,
            LocalDate joiningDate,
            PlatformEmploymentType employmentType,
            String workLocation
    ) {
        this.platformUserId = platformUserId;
        this.employeeCode = employeeCode;
        this.department = department;
        this.designation = designation;
        this.managerName = managerName;
        this.joiningDate = joiningDate;
        this.employmentType = employmentType;
        this.workLocation = workLocation;
    }

    @PostLoad
    @PostPersist
    void markStored() {
        newProfile = false;
    }

    @Override
    public Long getId() {
        return platformUserId;
    }

    @Override
    public boolean isNew() {
        return newProfile;
    }

    public String getEmployeeCode() {
        return employeeCode;
    }

    public String getDepartment() {
        return department;
    }

    public String getDesignation() {
        return designation;
    }

    public String getManagerName() {
        return managerName;
    }

    public LocalDate getJoiningDate() {
        return joiningDate;
    }

    public PlatformEmploymentType getEmploymentType() {
        return employmentType;
    }

    public String getWorkLocation() {
        return workLocation;
    }
}

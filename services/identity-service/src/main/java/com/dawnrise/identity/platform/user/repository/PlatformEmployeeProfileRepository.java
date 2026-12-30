package com.dawnrise.identity.platform.user.repository;

import com.dawnrise.identity.platform.user.entity.PlatformEmployeeProfile;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PlatformEmployeeProfileRepository
        extends JpaRepository<PlatformEmployeeProfile, Long> {

    boolean existsByEmployeeCodeIgnoreCase(String employeeCode);
}

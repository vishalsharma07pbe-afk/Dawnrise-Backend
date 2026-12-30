package com.dawnrise.identity.platform.user.mapper;

import com.dawnrise.identity.platform.user.dto.PlatformEmploymentResponse;
import com.dawnrise.identity.platform.user.dto.PlatformUserResponse;
import com.dawnrise.identity.platform.user.entity.PlatformEmployeeProfile;
import com.dawnrise.identity.platform.user.entity.PlatformUser;
import org.springframework.stereotype.Component;

@Component
public class PlatformUserMapper {

    public PlatformUserResponse toResponse(
            PlatformUser platformUser
    ) {
        if (platformUser == null) {
            return null;
        }

        return new PlatformUserResponse(
                platformUser.getId(),
                platformUser.getUsername(),
                platformUser.getFirstName(),
                platformUser.getMiddleName(),
                platformUser.getLastName(),
                platformUser.getEmail(),
                platformUser.getPhone(),
                platformUser.getRoles(),
                platformUser.getStatus(),
                platformUser.getLastLoginAt(),
                platformUser.getCreatedAt(),
                platformUser.getUpdatedAt()
        );
    }

    public PlatformUserResponse toResponse(
            PlatformUser platformUser,
            PlatformEmployeeProfile profile
    ) {
        PlatformUserResponse response = toResponse(platformUser);

        if (response != null && profile != null) {
            response.setEmployment(new PlatformEmploymentResponse(
                    profile.getEmployeeCode(),
                    profile.getDepartment(),
                    profile.getDesignation(),
                    profile.getManagerName(),
                    profile.getJoiningDate(),
                    profile.getEmploymentType(),
                    profile.getWorkLocation()
            ));
        }

        return response;
    }
}

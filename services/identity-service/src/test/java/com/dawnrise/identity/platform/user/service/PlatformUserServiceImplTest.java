package com.dawnrise.identity.platform.user.service;

import com.dawnrise.identity.common.exception.DuplicateResourceException;
import com.dawnrise.identity.platform.audit.service.PlatformSecurityAuditService;
import com.dawnrise.identity.platform.auth.activation.event.PlatformUserActivationRequestedEvent;
import com.dawnrise.identity.platform.auth.security.PlatformAuthorizationContext;
import com.dawnrise.identity.platform.permission.enums.PlatformPermissionCode;
import com.dawnrise.identity.platform.user.dto.CreatePlatformUserRequest;
import com.dawnrise.identity.platform.user.dto.PlatformEmploymentRequest;
import com.dawnrise.identity.platform.user.dto.PlatformUserResponse;
import com.dawnrise.identity.platform.user.entity.PlatformUser;
import com.dawnrise.identity.platform.user.enums.PlatformEmploymentType;
import com.dawnrise.identity.platform.user.enums.PlatformRole;
import com.dawnrise.identity.platform.user.enums.PlatformUserStatus;
import com.dawnrise.identity.platform.user.mapper.PlatformUserMapper;
import com.dawnrise.identity.platform.user.policy.PlatformRoleAssignmentPolicy;
import com.dawnrise.identity.platform.user.repository.PlatformEmployeeProfileRepository;
import com.dawnrise.identity.platform.user.repository.PlatformUserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDate;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PlatformUserServiceImplTest {

    @Mock
    private PlatformUserRepository userRepository;
    @Mock
    private PlatformEmployeeProfileRepository profileRepository;
    @Mock
    private ApplicationEventPublisher eventPublisher;
    @Mock
    private PlatformSecurityAuditService auditService;

    private PlatformUserServiceImpl service;

    @BeforeEach
    void setUp() {
        service = new PlatformUserServiceImpl(
                userRepository,
                profileRepository,
                new PlatformUserMapper(),
                new PlatformRoleAssignmentPolicy(),
                eventPublisher,
                auditService
        );

        PlatformUser actor = new PlatformUser();
        actor.setStatus(PlatformUserStatus.ACTIVE);
        when(userRepository.findById(1L)).thenReturn(Optional.of(actor));

        lenient().when(userRepository.save(any())).thenAnswer(invocation -> {
            PlatformUser user = invocation.getArgument(0);
            ReflectionTestUtils.setField(user, "id", 9L);
            return user;
        });
        lenient().when(profileRepository.saveAndFlush(any()))
                .thenAnswer(invocation -> invocation.getArgument(0));
    }

    @Test
    void createStoresEmploymentAndSendsInvitation() {
        PlatformUserResponse response =
                service.createPlatformUser(admin(), request(employment()));

        assertEquals(9L, response.getId());
        assertEquals(PlatformUserStatus.PENDING_ACTIVATION, response.getStatus());
        assertEquals("DR-0248", response.getEmployment().employeeCode());
        assertEquals("Engineering", response.getEmployment().department());
        assertNull(response.getEmployment().managerName());
        verify(eventPublisher).publishEvent(any(PlatformUserActivationRequestedEvent.class));
    }

    @Test
    void createWithoutEmploymentStillWorks() {
        PlatformUserResponse response =
                service.createPlatformUser(admin(), request(null));

        assertNull(response.getEmployment());
        verifyNoInteractions(profileRepository);
    }

    @Test
    void createRejectsKnownEmployeeCodeBeforeSavingUser() {
        when(profileRepository.existsByEmployeeCodeIgnoreCase("DR-0248"))
                .thenReturn(true);

        assertThrows(
                DuplicateResourceException.class,
                () -> service.createPlatformUser(admin(), request(employment()))
        );

        verify(userRepository, never()).save(any());
    }

    @Test
    void createReportsEmployeeCodeClaimedConcurrently() {
        when(profileRepository.saveAndFlush(any()))
                .thenThrow(new DataIntegrityViolationException("duplicate"));

        assertThrows(
                DuplicateResourceException.class,
                () -> service.createPlatformUser(admin(), request(employment()))
        );

        verifyNoInteractions(eventPublisher);
    }

    @Test
    void identityAdminCannotGrantSuperAdmin() {
        CreatePlatformUserRequest request = request(employment());
        request.setRoles(Set.of(PlatformRole.PLATFORM_SUPER_ADMIN));

        assertThrows(
                AccessDeniedException.class,
                () -> service.createPlatformUser(admin(), request)
        );
    }

    private static PlatformAuthorizationContext admin() {
        return new PlatformAuthorizationContext(
                1L,
                "identity.admin",
                Set.of(PlatformRole.PLATFORM_IDENTITY_ADMIN),
                Set.of(
                        PlatformPermissionCode.PLATFORM_USER_CREATE,
                        PlatformPermissionCode.PLATFORM_ROLE_ASSIGN
                )
        );
    }

    private static CreatePlatformUserRequest request(
            PlatformEmploymentRequest employment
    ) {
        CreatePlatformUserRequest request = new CreatePlatformUserRequest();
        request.setUsername("aditi.sharma");
        request.setFirstName("Aditi");
        request.setLastName("Sharma");
        request.setEmail("aditi@dawnrise.in");
        request.setRoles(Set.of(PlatformRole.SALES));
        request.setEmployment(employment);
        return request;
    }

    private static PlatformEmploymentRequest employment() {
        return new PlatformEmploymentRequest(
                " dr-0248 ",
                "Engineering",
                "Product Designer",
                " ",
                LocalDate.of(2026, 12, 30),
                PlatformEmploymentType.FULL_TIME,
                "Bengaluru"
        );
    }
}

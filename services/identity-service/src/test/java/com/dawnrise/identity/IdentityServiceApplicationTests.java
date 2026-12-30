package com.dawnrise.identity;

import com.dawnrise.identity.auth.activation.repository.UserActivationTokenRepository;
import com.dawnrise.identity.auth.passwordreset.repository.UserPasswordResetTokenRepository;
import com.dawnrise.identity.auth.refreshtoken.repository.RefreshTokenRepository;
import com.dawnrise.identity.auth.parentsession.repository.ParentSessionRepository;
import com.dawnrise.identity.auth.session.repository.AuthenticatedSessionRepository;
import com.dawnrise.identity.organization.provisioning.repository.OrganizationProvisioningRequestRepository;
import com.dawnrise.identity.organization.repository.OrganizationRepository;
import com.dawnrise.identity.permission.repository.RolePermissionRepository;
import com.dawnrise.identity.platform.audit.repository.PlatformSecurityAuditEventRepository;
import com.dawnrise.identity.platform.auth.activation.repository.PlatformUserActivationTokenRepository;
import com.dawnrise.identity.platform.auth.refreshtoken.repository.PlatformRefreshTokenRepository;
import com.dawnrise.identity.platform.auth.passwordreset.repository.PlatformUserPasswordResetTokenRepository;
import com.dawnrise.identity.platform.permission.repository.PlatformRolePermissionRepository;
import com.dawnrise.identity.platform.user.repository.PlatformEmployeeProfileRepository;
import com.dawnrise.identity.platform.user.repository.PlatformUserRepository;
import com.dawnrise.identity.profilechange.repository.ProfileChangeRequestRepository;
import com.dawnrise.identity.roleapproval.repository.RoleAssignmentApprovalRepository;
import com.dawnrise.identity.roleapproval.repository.RoleAssignmentRequestRepository;
import com.dawnrise.identity.roleremoval.repository.RoleRemovalApprovalRepository;
import com.dawnrise.identity.roleremoval.repository.RoleRemovalRequestRepository;
import com.dawnrise.identity.securityaudit.repository.SecurityAuditEventRepository;
import com.dawnrise.identity.studentguardian.repository.StudentGuardianRelationshipRepository;
import com.dawnrise.identity.user.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.ScheduledAnnotationBeanPostProcessor;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

@SpringBootTest(properties = "spring.autoconfigure.exclude="
        + "org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration,"
        + "org.springframework.boot.hibernate.autoconfigure.HibernateJpaAutoConfiguration,"
        + "org.springframework.boot.flyway.autoconfigure.FlywayAutoConfiguration")
class IdentityServiceApplicationTests {

    @Autowired
    private ApplicationContext context;

    @MockitoBean
    private UserRepository userRepository;
    @MockitoBean
    private RoleAssignmentRequestRepository requestRepository;
    @MockitoBean
    private RoleAssignmentApprovalRepository approvalRepository;
    @MockitoBean
    private RoleRemovalRequestRepository removalRequestRepository;
    @MockitoBean
    private RoleRemovalApprovalRepository removalApprovalRepository;
    @MockitoBean
    private ProfileChangeRequestRepository profileChangeRequestRepository;
    @MockitoBean
    private SecurityAuditEventRepository securityAuditEventRepository;
    @MockitoBean
    private StudentGuardianRelationshipRepository
            studentGuardianRelationshipRepository;
    @MockitoBean
    private UserActivationTokenRepository activationTokenRepository;
    @MockitoBean
    private UserPasswordResetTokenRepository passwordResetTokenRepository;
    @MockitoBean
    private RefreshTokenRepository refreshTokenRepository;
    @MockitoBean
    private ParentSessionRepository parentSessionRepository;
    @MockitoBean
    private AuthenticatedSessionRepository authenticatedSessionRepository;
    @MockitoBean
    private RolePermissionRepository rolePermissionRepository;
    @MockitoBean
    private OrganizationRepository organizationRepository;
    @MockitoBean
    private OrganizationProvisioningRequestRepository
            organizationProvisioningRequestRepository;
    @MockitoBean
    private PlatformUserRepository platformUserRepository;
    @MockitoBean
    private PlatformEmployeeProfileRepository platformEmployeeProfileRepository;
    @MockitoBean
    private PlatformUserActivationTokenRepository
            platformUserActivationTokenRepository;
    @MockitoBean
    private PlatformRolePermissionRepository
            platformRolePermissionRepository;
    @MockitoBean
    private PlatformRefreshTokenRepository platformRefreshTokenRepository;
    @MockitoBean
    private PlatformUserPasswordResetTokenRepository
            platformUserPasswordResetTokenRepository;
    @MockitoBean
    private PlatformSecurityAuditEventRepository
            platformSecurityAuditEventRepository;
    @MockitoBean
    private JavaMailSender mailSender;
    @MockitoBean
    private NamedParameterJdbcTemplate notificationJdbcTemplate;
    @MockitoBean
    private JdbcClient jdbcClient;

    @Test
    void contextLoads() {
        org.assertj.core.api.Assertions.assertThat(
                context.getBeansOfType(ScheduledAnnotationBeanPostProcessor.class)).isNotEmpty();
        org.assertj.core.api.Assertions.assertThat(context.containsBean("notificationEmailDeliveryWorker")).isTrue();
        org.assertj.core.api.Assertions.assertThat(context.containsBean("notificationSmsDeliveryWorker")).isFalse();
    }

}

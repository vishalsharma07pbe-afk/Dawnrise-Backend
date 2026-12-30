package com.dawnrise.identity.accountclosure;

import com.dawnrise.identity.accountclosure.AccountClosureDtos.ClosureView;
import com.dawnrise.identity.accountclosure.AccountClosureDtos.CreateInput;
import com.dawnrise.identity.accountclosure.AccountClosureDtos.DecisionInput;
import com.dawnrise.identity.auth.refreshtoken.service.RefreshTokenService;
import com.dawnrise.identity.common.exception.DuplicateResourceException;
import com.dawnrise.identity.common.exception.ResourceNotFoundException;
import com.dawnrise.identity.roleapproval.enums.ApprovalDecision;
import com.dawnrise.identity.roleapproval.exception.ApprovalNotAllowedException;
import com.dawnrise.identity.roleapproval.exception.InvalidApprovalStateException;
import com.dawnrise.identity.roleremoval.exception.ProtectedRoleRemovalException;
import com.dawnrise.identity.roleremoval.policy.ProtectedRoleRemovalPolicy;
import com.dawnrise.identity.securityaudit.service.SecurityAuditService;
import com.dawnrise.identity.user.entity.User;
import com.dawnrise.identity.user.enums.UserRole;
import com.dawnrise.identity.user.enums.UserStatus;
import com.dawnrise.identity.user.policy.UserManagementScope;
import com.dawnrise.identity.user.repository.UserRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AccountClosureServicePostgresTest {
    private static final long ORG = 7;
    private static final DecisionInput YES = new DecisionInput(ApprovalDecision.APPROVED, null);

    private final Map<Long, User> people = new HashMap<>();
    private final RefreshTokenService refreshTokens = mock(RefreshTokenService.class);
    private final UserRepository users = mock(UserRepository.class);
    private String schema;
    private JdbcClient admin;
    private AccountClosureService service;

    @BeforeEach
    void setUp() throws Exception {
        String baseUrl = System.getenv("COMMUNICATION_TEST_DATABASE_URL");
        assumeTrue(baseUrl != null && !baseUrl.isBlank(), "Disposable PostgreSQL is required");
        assumeTrue("true".equals(System.getenv("COMMUNICATION_TEST_DATABASE_DISPOSABLE")),
                "Explicit disposable database confirmation is required");
        schema = "account_closure_" + UUID.randomUUID().toString().replace("-", "");
        admin = JdbcClient.create(new DriverManagerDataSource(baseUrl, "postgres", ""));
        admin.sql("CREATE SCHEMA " + schema).update();
        var source = new DriverManagerDataSource(baseUrl + (baseUrl.contains("?") ? "&" : "?")
                + "currentSchema=" + schema, "postgres", "");
        JdbcClient db = JdbcClient.create(source);
        db.sql("CREATE TABLE organizations(id BIGINT PRIMARY KEY); CREATE TABLE users(id BIGINT PRIMARY KEY);"
                + "INSERT INTO organizations VALUES(7),(8)").update();
        try (var connection = source.getConnection()) {
            ScriptUtils.executeSqlScript(connection,
                    new ClassPathResource("db/migration/V76__create_account_closure_requests.sql"));
        }
        person(1, UserRole.ADMIN);
        person(2, UserRole.PRINCIPAL);
        person(3, UserRole.GOVERNING_AUTHORITY);
        person(4, UserRole.HR);
        person(5, UserRole.TEACHER);
        person(6, UserRole.ADMIN);
        person(9, UserRole.ADMIN);
        person(10, UserRole.GOVERNING_AUTHORITY);
        people.keySet().forEach(id -> db.sql("INSERT INTO users VALUES(" + id + ")").update());
        when(users.findByOrganizationIdAndId(eq(ORG), anyLong()))
                .thenAnswer(call -> Optional.ofNullable(people.get(call.<Long>getArgument(1))));
        when(users.findByOrganizationIdAndIdForUpdate(eq(ORG), anyLong()))
                .thenAnswer(call -> Optional.ofNullable(people.get(call.<Long>getArgument(1))));
        when(users.findAllByOrganizationIdAndIdIn(eq(ORG), any())).thenAnswer(call ->
                call.<Collection<Long>>getArgument(1).stream().map(people::get).toList());
        when(users.countByOrganizationIdAndStatusAndRole(eq(ORG), eq(UserStatus.ACTIVE), any()))
                .thenAnswer(call -> people.values().stream()
                        .filter(user -> user.getStatus() == UserStatus.ACTIVE && user.hasRole(call.getArgument(2))).count());
        service = new AccountClosureService(db, users, new UserManagementScope(), new ProtectedRoleRemovalPolicy(users),
                refreshTokens, mock(SecurityAuditService.class), mock(ApplicationEventPublisher.class));
    }

    @AfterEach
    void cleanUp() {
        if (schema != null) {
            admin.sql("DROP SCHEMA " + schema + " CASCADE").update();
        }
    }

    @Test
    void accountClosesOnlyAfterTwoDifferentApprovers() {
        long id = ask(4, 5).id();
        assertThrows(DuplicateResourceException.class, () -> ask(1, 5));

        ClosureView first = service.decide(ORG, 1, id, YES);
        assertEquals("PENDING", first.status());
        assertFalse(first.canDecide());
        assertEquals(UserStatus.ACTIVE, people.get(5L).getStatus());
        assertThrows(DuplicateResourceException.class, () -> service.decide(ORG, 1, id, YES));
        verify(refreshTokens, never()).revokeAllForUser(anyLong());

        assertEquals("APPROVED", service.decide(ORG, 2, id, YES).status());
        assertEquals(UserStatus.INACTIVE, people.get(5L).getStatus());
        verify(refreshTokens).revokeAllForUser(5L);
        assertThrows(InvalidApprovalStateException.class, () -> service.decide(ORG, 3, id, YES));
    }

    @Test
    void requesterTargetAndJuniorRolesCannotApprove() {
        long id = ask(1, 5).id();
        assertThrows(ApprovalNotAllowedException.class, () -> service.decide(ORG, 1, id, YES));
        assertThrows(ApprovalNotAllowedException.class, () -> service.decide(ORG, 4, id, YES));
        assertThrows(ApprovalNotAllowedException.class, () -> service.decide(ORG, 5, id, YES));
        long senior = ask(3, 1).id();
        assertThrows(ApprovalNotAllowedException.class, () -> service.decide(ORG, 1, senior, YES));
    }

    @Test
    void seniorAccountsNeedTheGoverningAuthority() {
        assertThrows(ApprovalNotAllowedException.class, () -> ask(1, 2));
        assertThrows(ApprovalNotAllowedException.class, () -> ask(4, 2));
        long id = ask(3, 2).id();
        service.decide(ORG, 1, id, YES);
        assertEquals("APPROVED", service.decide(ORG, 6, id, YES).status());
        assertEquals(UserStatus.INACTIVE, people.get(2L).getStatus());
    }

    @Test
    void lastGoverningAuthorityIsProtected() {
        long id = ask(3, 10).id();
        people.get(3L).setStatus(UserStatus.SUSPENDED);
        assertThrows(ProtectedRoleRemovalException.class, () -> service.decide(ORG, 1, id, YES));
    }

    @Test
    void rejectionNeedsAReasonAndKeepsTheAccount() {
        long id = ask(4, 5).id();
        assertThrows(IllegalArgumentException.class,
                () -> service.decide(ORG, 2, id, new DecisionInput(ApprovalDecision.REJECTED, " ")));
        assertEquals("REJECTED",
                service.decide(ORG, 2, id, new DecisionInput(ApprovalDecision.REJECTED, "Still employed")).status());
        assertEquals(UserStatus.ACTIVE, people.get(5L).getStatus());
        assertEquals("PENDING", ask(4, 5).status());
    }

    @Test
    void anotherSchoolCannotSeeOrDecideTheRequest() {
        long id = ask(4, 5).id();
        when(users.findByOrganizationIdAndId(8L, 9L)).thenReturn(Optional.of(people.get(9L)));
        assertThrows(ResourceNotFoundException.class, () -> service.decide(8, 9, id, YES));
        assertThrows(ResourceNotFoundException.class, () -> service.cancel(8, 9, id));
        assertTrue(service.list(8, 9).isEmpty());
        assertEquals(1, service.list(ORG, 2).size());
    }

    @Test
    void onlyTheRequesterCancelsAndOnlySeesTheirOwnRequests() {
        long id = ask(1, 5).id();
        assertTrue(service.list(ORG, 4).isEmpty());
        assertThrows(ApprovalNotAllowedException.class, () -> service.cancel(ORG, 2, id));
        assertEquals("CANCELLED", service.cancel(ORG, 1, id).status());
    }

    private ClosureView ask(long actor, long target) {
        return service.create(ORG, actor, new CreateInput(target, "Left the school"));
    }

    private void person(long id, UserRole role) {
        User user = new User();
        ReflectionTestUtils.setField(user, "id", id);
        user.setOrganizationId(ORG);
        user.setUsername("user" + id);
        user.setFirstName("User " + id);
        user.setRoles(Set.of(role));
        user.setStatus(UserStatus.ACTIVE);
        people.put(id, user);
    }
}

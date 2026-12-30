package com.dawnrise.identity.accountclosure;

import com.dawnrise.identity.accountclosure.AccountClosureDtos.ClosureView;
import com.dawnrise.identity.accountclosure.AccountClosureDtos.CreateInput;
import com.dawnrise.identity.accountclosure.AccountClosureDtos.DecisionInput;
import com.dawnrise.identity.accountclosure.AccountClosureDtos.DecisionView;
import com.dawnrise.identity.auth.refreshtoken.service.RefreshTokenService;
import com.dawnrise.identity.common.exception.DuplicateResourceException;
import com.dawnrise.identity.common.exception.ResourceNotFoundException;
import com.dawnrise.identity.notification.securityevent.IdentitySecurityNotificationEvent;
import com.dawnrise.identity.roleapproval.enums.ApprovalDecision;
import com.dawnrise.identity.roleapproval.exception.ApprovalNotAllowedException;
import com.dawnrise.identity.roleapproval.exception.InvalidApprovalStateException;
import com.dawnrise.identity.roleremoval.policy.ProtectedRoleRemovalPolicy;
import com.dawnrise.identity.securityaudit.enums.SecurityAuditAction;
import com.dawnrise.identity.securityaudit.enums.SecurityAuditOutcome;
import com.dawnrise.identity.securityaudit.service.SecurityAuditService;
import com.dawnrise.identity.user.entity.User;
import com.dawnrise.identity.user.enums.UserRole;
import com.dawnrise.identity.user.enums.UserStatus;
import com.dawnrise.identity.user.policy.UserManagementScope;
import com.dawnrise.identity.user.repository.UserRepository;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** Closing an account is permanent: one person asks and two other senior people must agree. */
@Service
@Transactional
public class AccountClosureService {
    static final int APPROVALS_REQUIRED = 2;

    private final JdbcClient db;
    private final UserRepository users;
    private final UserManagementScope scope;
    private final ProtectedRoleRemovalPolicy lastHolder;
    private final RefreshTokenService refreshTokens;
    private final SecurityAuditService audit;
    private final ApplicationEventPublisher events;

    public AccountClosureService(JdbcClient db, UserRepository users, UserManagementScope scope,
                                 ProtectedRoleRemovalPolicy lastHolder, RefreshTokenService refreshTokens,
                                 SecurityAuditService audit, ApplicationEventPublisher events) {
        this.db = db;
        this.users = users;
        this.scope = scope;
        this.lastHolder = lastHolder;
        this.refreshTokens = refreshTokens;
        this.audit = audit;
        this.events = events;
    }

    @Transactional(readOnly = true)
    public List<ClosureView> list(long organizationId, long viewerId) {
        User viewer = activeUser(organizationId, viewerId);
        boolean approver = approverRole(viewer.getRoles()) != null;
        List<Row> rows = db.sql("""
                SELECT id,target_user_id,reason,status,requested_by_user_id,created_at,decided_at
                FROM account_closure_requests
                WHERE organization_id=:org AND (:all OR requested_by_user_id=:viewer)
                ORDER BY (status='PENDING') DESC,id DESC LIMIT 100
                """).param("org", organizationId).param("all", approver).param("viewer", viewerId)
                .query(Row.class).list();
        return views(organizationId, viewer, rows);
    }

    public ClosureView create(long organizationId, long actorId, CreateInput input) {
        User actor = activeUser(organizationId, actorId);
        if (actorId == input.userId()) {
            throw new ApprovalNotAllowedException("You cannot close your own account");
        }
        User target = users.findByOrganizationIdAndIdForUpdate(organizationId, input.userId())
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));
        if (!scope.canView(actor.getRoles(), target.getRoles())) {
            throw new ResourceNotFoundException("User not found");
        }
        if (!scope.canManage(actor.getRoles(), target.getRoles())) {
            throw new ApprovalNotAllowedException("This account is managed by a more senior role");
        }
        requireClosable(organizationId, target);
        long id = db.sql("""
                INSERT INTO account_closure_requests(organization_id,target_user_id,reason,requested_by_user_id)
                VALUES(:org,:target,:reason,:actor) ON CONFLICT DO NOTHING RETURNING id
                """).param("org", organizationId).param("target", target.getId())
                .param("reason", input.reason().trim()).param("actor", actorId)
                .query(Long.class).optional()
                .orElseThrow(() -> new DuplicateResourceException("Closing this account is already waiting for approval"));
        audit.record(organizationId, actorId, SecurityAuditAction.ACCOUNT_CLOSURE_REQUEST_CREATE,
                SecurityAuditOutcome.SUCCESS, "ACCOUNT_CLOSURE_REQUEST", id, Map.of("targetUserId", target.getId()));
        return view(organizationId, actor, id);
    }

    public ClosureView decide(long organizationId, long actorId, long requestId, DecisionInput input) {
        User approver = activeUser(organizationId, actorId);
        UserRole role = approverRole(approver.getRoles());
        if (role == null) {
            throw new ApprovalNotAllowedException("Only senior roles can decide this request");
        }
        Row request = lockPending(organizationId, requestId);
        if (request.requestedByUserId() == actorId) {
            throw new ApprovalNotAllowedException("Someone else must decide a request you made");
        }
        if (request.targetUserId() == actorId) {
            throw new ApprovalNotAllowedException("You cannot decide a request about your own account");
        }
        boolean rejected = input.decision() == ApprovalDecision.REJECTED;
        String comment = input.comment() == null || input.comment().isBlank() ? null : input.comment().trim();
        if (rejected && comment == null) {
            throw new IllegalArgumentException("Give a reason for rejecting this request");
        }
        List<Decision> decisions = decisions(organizationId, Set.of(requestId));
        if (decisions.stream().anyMatch(item -> item.approverUserId() == actorId)) {
            throw new DuplicateResourceException("You have already decided this request");
        }
        User target = users.findByOrganizationIdAndIdForUpdate(organizationId, request.targetUserId())
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));
        if (!rejected) {
            requireClosable(organizationId, target);
            requireGoverningInvolvement(organizationId, request, target, role, decisions);
        }
        db.sql("""
                INSERT INTO account_closure_decisions(request_id,organization_id,approver_user_id,approver_role,decision,comment)
                VALUES(:id,:org,:actor,:role,:decision,:comment)
                """).param("id", requestId).param("org", organizationId).param("actor", actorId)
                .param("role", role.name()).param("decision", input.decision().name()).param("comment", comment).update();
        audit.record(organizationId, actorId, SecurityAuditAction.ACCOUNT_CLOSURE_DECISION,
                rejected ? SecurityAuditOutcome.REJECTED : SecurityAuditOutcome.SUCCESS,
                "ACCOUNT_CLOSURE_REQUEST", requestId,
                Map.of("targetUserId", target.getId(), "decision", input.decision()));
        if (rejected) {
            finish(organizationId, requestId, "REJECTED");
        } else if (decisions.size() + 1 >= APPROVALS_REQUIRED) {
            finish(organizationId, requestId, "APPROVED");
            close(organizationId, actorId, requestId, target);
        }
        return view(organizationId, approver, requestId);
    }

    public ClosureView cancel(long organizationId, long actorId, long requestId) {
        User actor = activeUser(organizationId, actorId);
        if (lockPending(organizationId, requestId).requestedByUserId() != actorId) {
            throw new ApprovalNotAllowedException("Only the person who asked can cancel this request");
        }
        finish(organizationId, requestId, "CANCELLED");
        audit.record(organizationId, actorId, SecurityAuditAction.ACCOUNT_CLOSURE_REQUEST_CANCEL,
                SecurityAuditOutcome.SUCCESS, "ACCOUNT_CLOSURE_REQUEST", requestId, Map.of());
        return view(organizationId, actor, requestId);
    }

    private void close(long organizationId, long actorId, long requestId, User target) {
        UserStatus previous = target.getStatus();
        target.setStatus(UserStatus.INACTIVE);
        users.save(target);
        refreshTokens.revokeAllForUser(target.getId());
        audit.record(organizationId, actorId, SecurityAuditAction.ACCOUNT_CLOSURE_FINAL_CLOSE,
                SecurityAuditOutcome.SUCCESS, "USER", target.getId(),
                Map.of("requestId", requestId, "fromStatus", previous));
        events.publishEvent(new IdentitySecurityNotificationEvent(organizationId, target.getId(),
                IdentitySecurityNotificationEvent.Kind.ACCOUNT_STATUS_CHANGED, "account-closure:" + requestId));
    }

    /** A senior account can only be closed when the governing authority asked for it or approved it. */
    private void requireGoverningInvolvement(long organizationId, Row request, User target, UserRole role,
                                             List<Decision> decisions) {
        if (target.getRoles().stream().noneMatch(UserManagementScope.SENIOR_ROLES::contains)
                || decisions.size() + 1 < APPROVALS_REQUIRED) {
            return;
        }
        boolean involved = role == UserRole.GOVERNING_AUTHORITY
                || decisions.stream().anyMatch(item -> item.approverRole() == UserRole.GOVERNING_AUTHORITY)
                || users.findByOrganizationIdAndId(organizationId, request.requestedByUserId())
                .filter(user -> user.hasRole(UserRole.GOVERNING_AUTHORITY)).isPresent();
        if (!involved) {
            throw new ApprovalNotAllowedException("The governing authority must also approve closing this account");
        }
    }

    private void requireClosable(long organizationId, User target) {
        if (target.getStatus() != UserStatus.ACTIVE && target.getStatus() != UserStatus.SUSPENDED) {
            throw new InvalidApprovalStateException("Only an active or suspended account can be closed");
        }
        target.getRoles().forEach(role -> lastHolder.assertRemovalAllowed(organizationId, target, role));
    }

    private Row lockPending(long organizationId, long requestId) {
        Row row = db.sql("""
                SELECT id,target_user_id,reason,status,requested_by_user_id,created_at,decided_at
                FROM account_closure_requests WHERE organization_id=:org AND id=:id FOR UPDATE
                """).param("org", organizationId).param("id", requestId).query(Row.class).optional()
                .orElseThrow(() -> new ResourceNotFoundException("Closing request not found"));
        if (!row.status().equals("PENDING")) {
            throw new InvalidApprovalStateException("This request has already been decided");
        }
        return row;
    }

    private void finish(long organizationId, long requestId, String status) {
        db.sql("""
                UPDATE account_closure_requests SET status=:status,decided_at=CURRENT_TIMESTAMP
                WHERE organization_id=:org AND id=:id
                """).param("status", status).param("org", organizationId).param("id", requestId).update();
    }

    private User activeUser(long organizationId, long userId) {
        return users.findByOrganizationIdAndId(organizationId, userId)
                .filter(user -> user.getStatus() == UserStatus.ACTIVE)
                .orElseThrow(() -> new ApprovalNotAllowedException("Only an active user can do this"));
    }

    private static UserRole approverRole(Set<UserRole> roles) {
        return Stream.of(UserRole.GOVERNING_AUTHORITY, UserRole.PRINCIPAL, UserRole.ADMIN)
                .filter(roles::contains).findFirst().orElse(null);
    }

    private ClosureView view(long organizationId, User viewer, long requestId) {
        List<Row> rows = db.sql("""
                SELECT id,target_user_id,reason,status,requested_by_user_id,created_at,decided_at
                FROM account_closure_requests WHERE organization_id=:org AND id=:id
                """).param("org", organizationId).param("id", requestId).query(Row.class).list();
        return views(organizationId, viewer, rows).getFirst();
    }

    private List<ClosureView> views(long organizationId, User viewer, List<Row> rows) {
        if (rows.isEmpty()) {
            return List.of();
        }
        Map<Long, List<Decision>> decisions = decisions(organizationId,
                rows.stream().map(Row::id).collect(Collectors.toSet())).stream()
                .collect(Collectors.groupingBy(Decision::requestId));
        Set<Long> people = Stream.concat(
                rows.stream().flatMap(row -> Stream.of(row.targetUserId(), row.requestedByUserId())),
                decisions.values().stream().flatMap(List::stream).map(Decision::approverUserId))
                .collect(Collectors.toSet());
        Map<Long, User> byId = users.findAllByOrganizationIdAndIdIn(organizationId, people).stream()
                .collect(Collectors.toMap(User::getId, user -> user));
        boolean approver = approverRole(viewer.getRoles()) != null;
        return rows.stream().map(row -> {
            User target = byId.get(row.targetUserId());
            List<Decision> made = decisions.getOrDefault(row.id(), List.of());
            boolean pending = row.status().equals("PENDING");
            boolean mine = row.requestedByUserId() == viewer.getId();
            return new ClosureView(row.id(), row.targetUserId(), name(target), target.getUsername(),
                    Set.copyOf(target.getRoles()), row.reason(), row.status(), row.requestedByUserId(),
                    name(byId.get(row.requestedByUserId())), row.createdAt(), row.decidedAt(), APPROVALS_REQUIRED,
                    made.stream().map(item -> new DecisionView(item.approverUserId(),
                            name(byId.get(item.approverUserId())), item.approverRole(), item.decision(),
                            item.comment(), item.decidedAt())).toList(),
                    pending && approver && !mine && row.targetUserId() != viewer.getId()
                            && made.stream().noneMatch(item -> item.approverUserId() == viewer.getId()),
                    pending && mine);
        }).toList();
    }

    private List<Decision> decisions(long organizationId, Set<Long> requestIds) {
        return db.sql("""
                SELECT request_id,approver_user_id,approver_role,decision,comment,decided_at
                FROM account_closure_decisions WHERE organization_id=:org AND request_id IN (:ids) ORDER BY decided_at
                """).param("org", organizationId).param("ids", requestIds).query(Decision.class).list();
    }

    private static String name(User user) {
        return Stream.of(user.getFirstName(), user.getLastName())
                .filter(part -> part != null && !part.isBlank()).collect(Collectors.joining(" "));
    }

    record Row(long id, long targetUserId, String reason, String status, long requestedByUserId,
               OffsetDateTime createdAt, OffsetDateTime decidedAt) {
    }

    record Decision(long requestId, long approverUserId, UserRole approverRole, ApprovalDecision decision,
                    String comment, OffsetDateTime decidedAt) {
    }
}

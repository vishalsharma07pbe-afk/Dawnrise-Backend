package com.dawnrise.identity.accountclosure;

import com.dawnrise.identity.roleapproval.enums.ApprovalDecision;
import com.dawnrise.identity.user.enums.UserRole;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Set;

public final class AccountClosureDtos {
    private AccountClosureDtos() {
    }

    public record CreateInput(@Positive long userId, @NotBlank @Size(max = 500) String reason) {
    }

    public record DecisionInput(@NotNull ApprovalDecision decision, @Size(max = 500) String comment) {
    }

    public record DecisionView(long approverUserId, String approverName, UserRole approverRole,
                               ApprovalDecision decision, String comment, OffsetDateTime decidedAt) {
    }

    public record ClosureView(long id, long userId, String userName, String username, Set<UserRole> userRoles,
                              String reason, String status, long requestedByUserId, String requestedByName,
                              OffsetDateTime createdAt, OffsetDateTime decidedAt, int approvalsRequired,
                              List<DecisionView> decisions, boolean canDecide, boolean canCancel) {
    }
}

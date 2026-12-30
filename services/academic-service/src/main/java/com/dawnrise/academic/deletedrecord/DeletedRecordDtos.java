package com.dawnrise.academic.deletedrecord;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.OffsetDateTime;
import java.util.List;

public final class DeletedRecordDtos {
    private DeletedRecordDtos() {
    }

    public enum Decision { APPROVED, REJECTED }

    public record DeletionRequestInput(@NotBlank @Size(max = 500) String reason) {
    }

    public record DecisionInput(@NotNull Decision decision, @Size(max = 500) String comment) {
    }

    public record DecisionView(long approverUserId, Decision decision, String comment, OffsetDateTime decidedAt) {
    }

    public record DeletionRequestView(long id, String reason, long requestedByUserId, OffsetDateTime createdAt,
                                      int approvalsRequired, List<DecisionView> decisions,
                                      boolean canDecide, boolean canCancel) {
    }

    public record DeletedRecordView(long id, String type, String title, String detail, Long personUserId,
                                    Long deletedByUserId, OffsetDateTime deletedAt, DeletionRequestView request) {
    }
}

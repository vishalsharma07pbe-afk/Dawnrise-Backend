package com.dawnrise.school.operations.inventory;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.time.OffsetDateTime;
import java.util.List;

public final class InventoryDtos {
    private InventoryDtos() {}

    public record ItemInput(@NotBlank @Size(max = 160) String name,
                            @NotNull @Pattern(regexp = "LABORATORY|SPORTS|STATIONERY|IT|LIBRARY|FURNITURE|MAINTENANCE|MUSIC|CLEANING|OTHER")
                            String category, @NotBlank @Size(max = 120) String location, @NotBlank @Size(max = 24) String unit,
                            @Min(0) @Max(1000000) int minimumQuantity, Long expectedVersion) {}

    /** quantity is usable stock; damaged is counted separately. */
    public record ItemView(long id, String name, String category, String location, String unit, int quantity, int damaged,
                           int minimumQuantity, OffsetDateTime updatedAt, long version) {}

    /** COUNTED sets usable stock to the counted figure; every other kind adds to or takes from it. */
    public record MovementInput(@NotNull @Pattern(regexp = "RECEIVED|ISSUED|RETURNED|DAMAGED|REPAIRED|WRITTEN_OFF|COUNTED")
                                String kind, @Min(0) @Max(1000000) int quantity, @Size(max = 500) String note,
                                long expectedVersion) {}

    public record MovementView(long id, String kind, int quantity, int quantityAfter, int damagedAfter, String note,
                               long actorUserId, OffsetDateTime createdAt) {}

    public record PurchaseInput(@Positive long itemId, @Min(1) @Max(1000000) int quantity,
                                @NotBlank @Size(max = 500) String reason) {}

    public record PurchaseView(long id, long itemId, String itemName, String unit, int quantity, String reason, String status,
                               long requestedByUserId, Long decidedByUserId, String decisionNote,
                               OffsetDateTime createdAt, long version) {}

    public record DecisionInput(@NotNull @Pattern(regexp = "APPROVED|REJECTED") String decision, @Size(max = 500) String note,
                                long expectedVersion) {}

    public record VersionInput(long expectedVersion) {}

    public record Overview(long items, long lowStock, long outOfStock, long damaged, long purchaseRequests,
                           List<ItemView> attention) {}
}

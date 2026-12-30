package com.dawnrise.school.operations.hostel;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;

public final class HostelDtos {
    private HostelDtos() {}

    public record BlockInput(@NotBlank @Size(max = 120) String name, @NotNull @Pattern(regexp = "BOYS|GIRLS|MIXED") String residents,
                             @NotBlank @Size(max = 160) String wardenName,
                             @NotBlank @Pattern(regexp = "\\+?[0-9 ()-]{7,20}", message = "Enter a valid phone number")
                             String wardenPhone, Long expectedVersion) {}

    public record RoomInput(@Positive long blockId, @NotBlank @Size(max = 24) String roomNumber, @Size(max = 24) String floor,
                            @Min(1) @Max(50) int beds, @NotNull @Pattern(regexp = "AVAILABLE|CLOSED") String status,
                            Long expectedVersion) {}

    public record RoomView(long id, long blockId, String roomNumber, String floor, int beds, int occupied, String status,
                           long version) {}

    public record BlockView(long id, String name, String residents, String wardenName, String wardenPhone, long version,
                            List<RoomView> rooms) {}

    public record AllocationInput(@Positive long studentUserId, @Positive long roomId) {}

    public record ResidentView(long allocationId, long studentUserId, String studentName, long roomId, String roomNumber,
                               String blockName, LocalDate allocatedOn, Long openOutingId) {}

    public record OutingInput(@Positive long allocationId, @NotBlank @Size(max = 500) String reason,
                              @NotNull OffsetDateTime expectedReturnAt) {}

    public record OutingView(long id, long allocationId, String studentName, String blockName, String roomNumber, String reason,
                             OffsetDateTime leftAt, OffsetDateTime expectedReturnAt, OffsetDateTime returnedAt,
                             boolean late) {}

    public record Overview(long beds, long occupied, long available, long outNow, long lateNow) {}

    public record StudentHostel(String blockName, String roomNumber, String floor, String wardenName, String wardenPhone,
                                LocalDate allocatedOn, List<OutingView> outings) {}
}

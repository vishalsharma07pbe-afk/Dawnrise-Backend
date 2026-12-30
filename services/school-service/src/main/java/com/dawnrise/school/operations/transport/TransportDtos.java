package com.dawnrise.school.operations.transport;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.util.List;

public final class TransportDtos {
    private TransportDtos() {}

    private static final String PHONE = "\\+?[0-9 ()-]{7,20}";

    public record VehicleInput(@NotBlank @Size(max = 24) String registrationNumber, @Size(max = 160) String description,
                               @Min(1) @Max(200) int capacity,
                               @NotNull @Pattern(regexp = "ACTIVE|MAINTENANCE|RETIRED") String status,
                               LocalDate insuranceExpiresOn, LocalDate fitnessExpiresOn, Long expectedVersion) {}

    public record VehicleView(long id, String registrationNumber, String description, int capacity, String status,
                              LocalDate insuranceExpiresOn, LocalDate fitnessExpiresOn, long version) {}

    /** id is set for a stop that already exists, so students assigned to it stay assigned. */
    public record StopInput(Long id, @NotBlank @Size(max = 160) String name, @NotNull LocalTime pickupTime,
                            @NotNull LocalTime dropTime) {}

    public record RouteInput(@NotBlank @Size(max = 24) String code, @NotBlank @Size(max = 120) String name, Long vehicleId,
                             @NotBlank @Size(max = 160) String driverName,
                             @NotBlank @Pattern(regexp = PHONE, message = "Enter a valid phone number") String driverPhone,
                             @Size(max = 160) String attendantName, @NotNull @Pattern(regexp = "ACTIVE|INACTIVE") String status,
                             @NotEmpty @Size(max = 60) List<@NotNull @Valid StopInput> stops, Long expectedVersion) {}

    public record StopView(long id, int position, String name, LocalTime pickupTime, LocalTime dropTime) {}

    public record RouteView(long id, String code, String name, Long vehicleId, String registrationNumber, Integer capacity,
                            String vehicleStatus, String driverName, String driverPhone, String attendantName,
                            String status, int studentCount, long version, List<StopView> stops) {}

    public record AssignmentInput(@Positive long studentUserId, @Positive long routeId, @Positive long stopId) {}

    public record AssignmentView(long id, long routeId, long stopId, long studentUserId, String studentName,
                                 String stopName, LocalDate startsOn) {}

    public record TripInput(@NotNull @Pattern(regexp = "PICKUP|DROP") String direction,
                            @NotNull @Pattern(regexp = "RUNNING|COMPLETED|CANCELLED") String status,
                            @Min(0) @Max(60) int completedStops, @Min(0) @Max(600) int delayMinutes,
                            @Size(max = 500) String note, Long expectedVersion) {}

    public record TripView(long id, long routeId, LocalDate tripDate, String direction, String status, int completedStops,
                           int delayMinutes, String note, OffsetDateTime updatedAt, long version) {}

    public record RouteToday(long id, String code, String name, String registrationNumber, String driverName,
                             int studentCount, int totalStops, TripView trip, String nextStop, LocalTime nextStopTime) {}

    public record Overview(long totalVehicles, long activeRoutes, long students, long running, long delayed,
                           long maintenance, long expiringDocuments, List<RouteToday> routes) {}

    public record StudentTransport(String routeCode, String routeName, String registrationNumber, String driverName,
                                   String driverPhone, String attendantName, String stopName, LocalTime pickupTime,
                                   LocalTime dropTime, TripView trip, String nextStop) {}
}

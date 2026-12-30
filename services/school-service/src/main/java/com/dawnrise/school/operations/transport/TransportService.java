package com.dawnrise.school.operations.transport;

import com.dawnrise.school.operations.common.OperationsActor;
import com.dawnrise.school.operations.common.OperationsSupport;
import com.dawnrise.school.operations.common.PeopleDirectory;
import com.dawnrise.school.operations.transport.TransportDtos.*;
import com.dawnrise.school.school.exception.ResourceNotFoundException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static com.dawnrise.school.operations.common.OperationsSupport.clean;

@Service
public class TransportService {
    private static final String MODULE = "TRANSPORT";

    private final JdbcClient db;
    private final PeopleDirectory people;
    private final OperationsSupport support;

    public TransportService(JdbcClient db, PeopleDirectory people, OperationsSupport support) {
        this.db = db;
        this.people = people;
        this.support = support;
    }

    public List<VehicleView> vehicles(long org) {
        return db.sql("SELECT * FROM transport_vehicles WHERE organization_id=:org ORDER BY status,registration_number")
                .param("org", org).query(VehicleView.class).list();
    }

    @Transactional
    public List<VehicleView> saveVehicle(OperationsActor actor, Long id, VehicleInput input) {
        long org = actor.organizationId();
        String registration = input.registrationNumber().trim().replaceAll("\\s+", " ").toUpperCase();
        boolean taken = db.sql("""
                SELECT EXISTS(SELECT 1 FROM transport_vehicles WHERE organization_id=:org
                  AND registration_number=:registration AND id<>:id)
                """).param("org", org).param("registration", registration).param("id", id == null ? 0 : id)
                .query(Boolean.class).single();
        if (taken) {
            throw new IllegalStateException("A vehicle with this registration number already exists");
        }
        long saved;
        if (id == null) {
            saved = bind(db.sql("""
                    INSERT INTO transport_vehicles(organization_id,registration_number,description,capacity,status,
                        insurance_expires_on,fitness_expires_on)
                    VALUES(:org,:registration,:description,:capacity,:status,:insurance,:fitness) RETURNING id
                    """), input).param("org", org).param("registration", registration).query(Long.class).single();
        } else {
            requireVersion("transport_vehicles", "Vehicle not found", org, id, input.expectedVersion());
            int busiest = db.sql("""
                    SELECT COALESCE(MAX(c.students),0) FROM (SELECT COUNT(a.id) students FROM transport_routes r
                      JOIN transport_assignments a ON a.route_id=r.id AND a.organization_id=r.organization_id AND a.ended_on IS NULL
                      WHERE r.organization_id=:org AND r.vehicle_id=:id GROUP BY r.id) c
                    """).param("org", org).param("id", id).query(Integer.class).single();
            if (input.capacity() < busiest) {
                throw new IllegalStateException("A route on this vehicle already has " + busiest + " students");
            }
            if (input.status().equals("RETIRED") && db.sql("""
                    SELECT EXISTS(SELECT 1 FROM transport_routes WHERE organization_id=:org AND vehicle_id=:id AND status='ACTIVE')
                    """).param("org", org).param("id", id).query(Boolean.class).single()) {
                throw new IllegalStateException("Move this vehicle's active routes before retiring it");
            }
            bind(db.sql("""
                    UPDATE transport_vehicles SET registration_number=:registration,description=:description,
                        capacity=:capacity,status=:status,insurance_expires_on=:insurance,fitness_expires_on=:fitness,
                        version=version+1,updated_at=CURRENT_TIMESTAMP WHERE organization_id=:org AND id=:id
                    """), input).param("org", org).param("registration", registration).param("id", id).update();
            saved = id;
        }
        support.audit(actor, MODULE, "VEHICLE", saved, id == null ? "CREATED" : "UPDATED", registration);
        return vehicles(org);
    }

    public List<RouteView> routes(long org) {
        Map<Long, List<StopView>> stops = db.sql("""
                SELECT * FROM transport_stops WHERE organization_id=:org ORDER BY route_id,position
                """).param("org", org).query((rs, row) -> Map.entry(rs.getLong("route_id"),
                        new StopView(rs.getLong("id"), rs.getInt("position"), rs.getString("name"),
                                rs.getObject("pickup_time", LocalTime.class), rs.getObject("drop_time", LocalTime.class))))
                .list().stream().collect(java.util.stream.Collectors.groupingBy(Map.Entry::getKey,
                        java.util.stream.Collectors.mapping(Map.Entry::getValue, java.util.stream.Collectors.toList())));
        return db.sql("""
                SELECT r.id,r.code,r.name,r.vehicle_id,v.registration_number,v.capacity,v.status vehicle_status,
                       r.driver_name,r.driver_phone,r.attendant_name,r.status,r.version,
                       (SELECT COUNT(*) FROM transport_assignments a WHERE a.organization_id=r.organization_id
                          AND a.route_id=r.id AND a.ended_on IS NULL) student_count
                FROM transport_routes r
                LEFT JOIN transport_vehicles v ON v.id=r.vehicle_id AND v.organization_id=r.organization_id
                WHERE r.organization_id=:org ORDER BY r.status,r.code
                """).param("org", org).query(RouteRow.class).list().stream()
                .map(row -> new RouteView(row.id(), row.code(), row.name(), row.vehicleId(), row.registrationNumber(),
                        row.capacity(), row.vehicleStatus(), row.driverName(), row.driverPhone(), row.attendantName(),
                        row.status(), row.studentCount(), row.version(), stops.getOrDefault(row.id(), List.of()))).toList();
    }

    @Transactional
    public List<RouteView> saveRoute(OperationsActor actor, Long id, RouteInput input) {
        long org = actor.organizationId();
        String code = input.code().trim().toUpperCase();
        boolean taken = db.sql("""
                SELECT EXISTS(SELECT 1 FROM transport_routes WHERE organization_id=:org AND code=:code AND id<>:id)
                """).param("org", org).param("code", code).param("id", id == null ? 0 : id).query(Boolean.class).single();
        if (taken) {
            throw new IllegalStateException("A route with this code already exists");
        }
        if (id != null) {
            requireVersion("transport_routes", "Route not found", org, id, input.expectedVersion());
        }
        int students = id == null ? 0 : activeStudents(org, id);
        if (input.vehicleId() != null) {
            VehicleView vehicle = db.sql("SELECT * FROM transport_vehicles WHERE organization_id=:org AND id=:id FOR UPDATE")
                    .param("org", org).param("id", input.vehicleId()).query(VehicleView.class).optional()
                    .orElseThrow(() -> new IllegalArgumentException("Choose a vehicle from this school"));
            if (vehicle.status().equals("RETIRED")) {
                throw new IllegalArgumentException("This vehicle is retired");
            }
            if (vehicle.capacity() < students) {
                throw new IllegalStateException("This vehicle is too small for the " + students + " students on the route");
            }
        }
        if (students > 0 && (input.vehicleId() == null || input.status().equals("INACTIVE"))) {
            throw new IllegalStateException("Move the students on this route before removing its vehicle or closing it");
        }
        long route;
        if (id == null) {
            route = bind(db.sql("""
                    INSERT INTO transport_routes(organization_id,code,name,vehicle_id,driver_name,driver_phone,attendant_name,status)
                    VALUES(:org,:code,:name,:vehicle,:driver,:phone,:attendant,:status) RETURNING id
                    """), input).param("org", org).param("code", code).query(Long.class).single();
        } else {
            bind(db.sql("""
                    UPDATE transport_routes SET code=:code,name=:name,vehicle_id=:vehicle,driver_name=:driver,
                        driver_phone=:phone,attendant_name=:attendant,status=:status,version=version+1,
                        updated_at=CURRENT_TIMESTAMP WHERE organization_id=:org AND id=:id
                    """), input).param("org", org).param("code", code).param("id", id).update();
            route = id;
        }
        saveStops(org, route, input.stops());
        support.audit(actor, MODULE, "ROUTE", route, id == null ? "CREATED" : "UPDATED", code);
        return routes(org);
    }

    private void saveStops(long org, long route, List<StopInput> stops) {
        Set<Long> existing = new HashSet<>(db.sql("SELECT id FROM transport_stops WHERE organization_id=:org AND route_id=:route")
                .param("org", org).param("route", route).query(Long.class).list());
        Set<Long> kept = new HashSet<>();
        for (StopInput stop : stops) {
            if (stop.id() != null && (!existing.contains(stop.id()) || !kept.add(stop.id()))) {
                throw new IllegalArgumentException("One of the stops does not belong to this route");
            }
        }
        existing.removeAll(kept);
        for (Long removed : existing) {
            boolean used = db.sql("SELECT EXISTS(SELECT 1 FROM transport_assignments WHERE organization_id=:org AND stop_id=:id)")
                    .param("org", org).param("id", removed).query(Boolean.class).single();
            if (used) {
                throw new IllegalStateException("A removed stop has students in its history. Rename it instead of removing it.");
            }
            db.sql("DELETE FROM transport_stops WHERE organization_id=:org AND id=:id").param("org", org)
                    .param("id", removed).update();
        }
        for (int index = 0; index < stops.size(); index++) {
            StopInput stop = stops.get(index);
            JdbcClient.StatementSpec statement = stop.id() == null
                    ? db.sql("""
                        INSERT INTO transport_stops(organization_id,route_id,position,name,pickup_time,drop_time)
                        VALUES(:org,:route,:position,:name,:pickup,:drop)
                        """)
                    : db.sql("""
                        UPDATE transport_stops SET position=:position,name=:name,pickup_time=:pickup,drop_time=:drop
                        WHERE organization_id=:org AND route_id=:route AND id=:id
                        """).param("id", stop.id());
            statement.param("org", org).param("route", route).param("position", index + 1).param("name", stop.name().trim())
                    .param("pickup", stop.pickupTime()).param("drop", stop.dropTime()).update();
        }
    }

    public List<AssignmentView> assignments(long org) {
        return db.sql("""
                SELECT a.id,a.route_id,a.stop_id,a.student_user_id,a.student_name,s.name stop_name,a.starts_on
                FROM transport_assignments a JOIN transport_stops s ON s.id=a.stop_id AND s.organization_id=a.organization_id
                WHERE a.organization_id=:org AND a.ended_on IS NULL ORDER BY a.route_id,s.position,LOWER(a.student_name),a.id
                """).param("org", org).query(AssignmentView.class).list();
    }

    /** Assigning a student who already travels moves them to the new route and keeps the old record as history. */
    @Transactional
    public List<AssignmentView> assign(OperationsActor actor, AssignmentInput input) {
        long org = actor.organizationId();
        PeopleDirectory.Person student = people.requireStudent(org, input.studentUserId());
        Seat seat = db.sql("""
                SELECT r.status,r.vehicle_id FROM transport_routes r WHERE r.organization_id=:org AND r.id=:route FOR UPDATE
                """).param("org", org).param("route", input.routeId()).query(Seat.class).optional()
                .orElseThrow(() -> new ResourceNotFoundException("Route not found"));
        if (!seat.status().equals("ACTIVE") || seat.vehicleId() == null) {
            throw new IllegalStateException("This route needs to be active and have a vehicle first");
        }
        boolean stopExists = db.sql("""
                SELECT EXISTS(SELECT 1 FROM transport_stops WHERE organization_id=:org AND route_id=:route AND id=:stop)
                """).param("org", org).param("route", input.routeId()).param("stop", input.stopId())
                .query(Boolean.class).single();
        if (!stopExists) {
            throw new IllegalArgumentException("Choose a stop on this route");
        }
        LocalDate today = support.today(org);
        db.sql("""
                UPDATE transport_assignments SET ended_on=GREATEST(starts_on,:today)
                WHERE organization_id=:org AND student_user_id=:student AND ended_on IS NULL
                """).param("today", today).param("org", org).param("student", student.userId()).update();
        int capacity = db.sql("SELECT capacity FROM transport_vehicles WHERE organization_id=:org AND id=:id")
                .param("org", org).param("id", seat.vehicleId()).query(Integer.class).single();
        if (activeStudents(org, input.routeId()) >= capacity) {
            throw new IllegalStateException("This vehicle is full");
        }
        long id = db.sql("""
                INSERT INTO transport_assignments(organization_id,route_id,stop_id,student_user_id,student_name,starts_on,created_by_user_id)
                VALUES(:org,:route,:stop,:student,:name,:today,:actor) RETURNING id
                """).param("org", org).param("route", input.routeId()).param("stop", input.stopId())
                .param("student", student.userId()).param("name", student.displayName()).param("today", today)
                .param("actor", actor.userId()).query(Long.class).single();
        support.audit(actor, MODULE, "ASSIGNMENT", id, "CREATED", student.displayName());
        return assignments(org);
    }

    @Transactional
    public List<AssignmentView> endAssignment(OperationsActor actor, long id) {
        long org = actor.organizationId();
        int changed = db.sql("""
                UPDATE transport_assignments SET ended_on=GREATEST(starts_on,:today)
                WHERE organization_id=:org AND id=:id AND ended_on IS NULL
                """).param("today", support.today(org)).param("org", org).param("id", id).update();
        if (changed == 0) {
            throw new ResourceNotFoundException("Active transport assignment not found");
        }
        support.audit(actor, MODULE, "ASSIGNMENT", id, "ENDED", null);
        return assignments(org);
    }

    /** Trip progress is reported by transport staff. There is no GPS feed. */
    @Transactional
    public Overview saveTrip(OperationsActor actor, long routeId, TripInput input) {
        long org = actor.organizationId();
        String status = db.sql("SELECT status FROM transport_routes WHERE organization_id=:org AND id=:id FOR UPDATE")
                .param("org", org).param("id", routeId).query(String.class).optional()
                .orElseThrow(() -> new ResourceNotFoundException("Route not found"));
        if (!status.equals("ACTIVE")) {
            throw new IllegalStateException("This route is not active");
        }
        int stops = db.sql("SELECT COUNT(*) FROM transport_stops WHERE organization_id=:org AND route_id=:id")
                .param("org", org).param("id", routeId).query(Integer.class).single();
        if (input.completedStops() > stops) {
            throw new IllegalArgumentException("This route has only " + stops + " stops");
        }
        LocalDate today = support.today(org);
        Long version = db.sql("""
                SELECT version FROM transport_trips WHERE organization_id=:org AND route_id=:route AND trip_date=:today
                  AND direction=:direction FOR UPDATE
                """).param("org", org).param("route", routeId).param("today", today).param("direction", input.direction())
                .query(Long.class).optional().orElse(null);
        OperationsSupport.requireVersion(version == null ? -1 : version,
                input.expectedVersion() == null ? -1 : input.expectedVersion());
        int completed = input.status().equals("COMPLETED") ? stops : input.completedStops();
        db.sql("""
                INSERT INTO transport_trips(organization_id,route_id,trip_date,direction,status,completed_stops,delay_minutes,note,updated_by_user_id)
                VALUES(:org,:route,:today,:direction,:status,:completed,:delay,:note,:actor)
                ON CONFLICT(organization_id,route_id,trip_date,direction) DO UPDATE SET status=EXCLUDED.status,
                    completed_stops=EXCLUDED.completed_stops,delay_minutes=EXCLUDED.delay_minutes,note=EXCLUDED.note,
                    updated_by_user_id=EXCLUDED.updated_by_user_id,version=transport_trips.version+1,updated_at=CURRENT_TIMESTAMP
                """).param("org", org).param("route", routeId).param("today", today).param("direction", input.direction())
                .param("status", input.status()).param("completed", completed).param("delay", input.delayMinutes())
                .param("note", clean(input.note())).param("actor", actor.userId()).update();
        support.audit(actor, MODULE, "ROUTE", routeId, "TRIP_" + input.status(),
                input.direction() + " · stop " + completed + " of " + stops + " · delay " + input.delayMinutes() + " min");
        return overview(org);
    }

    public Overview overview(long org) {
        LocalDate today = support.today(org);
        List<RouteToday> routes = routes(org).stream().filter(route -> route.status().equals("ACTIVE")).map(route -> {
            TripView trip = latestTrip(org, route.id(), today);
            StopView next = nextStop(route.stops(), trip);
            return new RouteToday(route.id(), route.code(), route.name(), route.registrationNumber(), route.driverName(),
                    route.studentCount(), route.stops().size(), trip, next == null ? null : next.name(),
                    next == null ? null : trip.direction().equals("DROP") ? next.dropTime() : next.pickupTime());
        }).toList();
        List<VehicleView> vehicles = vehicles(org).stream().filter(item -> !item.status().equals("RETIRED")).toList();
        LocalDate soon = today.plusDays(30);
        return new Overview(vehicles.size(), routes.size(), routes.stream().mapToLong(RouteToday::studentCount).sum(),
                routes.stream().filter(TransportService::running).count(),
                routes.stream().filter(route -> running(route) && route.trip().delayMinutes() > 0).count(),
                vehicles.stream().filter(item -> item.status().equals("MAINTENANCE")).count(),
                vehicles.stream().filter(item -> expiring(item.insuranceExpiresOn(), soon)
                        || expiring(item.fitnessExpiresOn(), soon)).count(), routes);
    }

    /** Empty when the student does not use school transport. */
    public List<StudentTransport> studentTransport(OperationsActor actor, long student) {
        people.requireSelfOrGuardian(actor, student);
        long org = actor.organizationId();
        List<AssignmentView> mine = db.sql("""
                SELECT a.id,a.route_id,a.stop_id,a.student_user_id,a.student_name,s.name stop_name,a.starts_on
                FROM transport_assignments a JOIN transport_stops s ON s.id=a.stop_id AND s.organization_id=a.organization_id
                WHERE a.organization_id=:org AND a.student_user_id=:student AND a.ended_on IS NULL
                """).param("org", org).param("student", student).query(AssignmentView.class).list();
        if (mine.isEmpty()) {
            return List.of();
        }
        AssignmentView assignment = mine.getFirst();
        RouteView route = routes(org).stream().filter(item -> item.id() == assignment.routeId()).findFirst().orElseThrow();
        StopView stop = route.stops().stream().filter(item -> item.id() == assignment.stopId()).findFirst().orElseThrow();
        TripView trip = latestTrip(org, route.id(), support.today(org));
        StopView next = nextStop(route.stops(), trip);
        return List.of(new StudentTransport(route.code(), route.name(), route.registrationNumber(), route.driverName(),
                route.driverPhone(), route.attendantName(), stop.name(), stop.pickupTime(), stop.dropTime(), trip,
                next == null ? null : next.name()));
    }

    private TripView latestTrip(long org, long route, LocalDate today) {
        return db.sql("""
                SELECT * FROM transport_trips WHERE organization_id=:org AND route_id=:route AND trip_date=:today
                ORDER BY CASE direction WHEN 'DROP' THEN 0 ELSE 1 END LIMIT 1
                """).param("org", org).param("route", route).param("today", today).query(TripView.class).optional()
                .orElse(null);
    }

    private static boolean running(RouteToday route) {
        return route.trip() != null && route.trip().status().equals("RUNNING");
    }

    private static boolean expiring(LocalDate date, LocalDate limit) {
        return date != null && !date.isAfter(limit);
    }

    /** The afternoon trip visits the stops in reverse. */
    private static StopView nextStop(List<StopView> stops, TripView trip) {
        if (trip == null || !trip.status().equals("RUNNING") || trip.completedStops() >= stops.size()) {
            return null;
        }
        int index = trip.direction().equals("DROP") ? stops.size() - 1 - trip.completedStops() : trip.completedStops();
        return stops.get(index);
    }

    private int activeStudents(long org, long route) {
        return db.sql("""
                SELECT COUNT(*) FROM transport_assignments WHERE organization_id=:org AND route_id=:route AND ended_on IS NULL
                """).param("org", org).param("route", route).query(Integer.class).single();
    }

    /** The table name is a constant supplied by this class. */
    private void requireVersion(String table, String missing, long org, long id, Long expected) {
        if (expected == null) {
            throw new IllegalArgumentException("The current version is required");
        }
        long version = db.sql("SELECT version FROM " + table + " WHERE organization_id=:org AND id=:id FOR UPDATE")
                .param("org", org).param("id", id).query(Long.class).optional()
                .orElseThrow(() -> new ResourceNotFoundException(missing));
        OperationsSupport.requireVersion(version, expected);
    }

    private static JdbcClient.StatementSpec bind(JdbcClient.StatementSpec statement, VehicleInput input) {
        return statement.param("description", clean(input.description())).param("capacity", input.capacity())
                .param("status", input.status()).param("insurance", input.insuranceExpiresOn())
                .param("fitness", input.fitnessExpiresOn());
    }

    private static JdbcClient.StatementSpec bind(JdbcClient.StatementSpec statement, RouteInput input) {
        return statement.param("name", input.name().trim()).param("vehicle", input.vehicleId())
                .param("driver", input.driverName().trim()).param("phone", input.driverPhone().trim())
                .param("attendant", clean(input.attendantName())).param("status", input.status());
    }

    record Seat(String status, Long vehicleId) {}
    record RouteRow(long id, String code, String name, Long vehicleId, String registrationNumber, Integer capacity,
                    String vehicleStatus, String driverName, String driverPhone, String attendantName, String status,
                    int studentCount, long version) {}
}

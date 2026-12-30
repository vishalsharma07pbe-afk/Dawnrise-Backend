package com.dawnrise.school.operations.hostel;

import com.dawnrise.school.operations.common.OperationsActor;
import com.dawnrise.school.operations.common.OperationsSupport;
import com.dawnrise.school.operations.common.PeopleDirectory;
import com.dawnrise.school.operations.hostel.HostelDtos.*;
import com.dawnrise.school.school.exception.ResourceNotFoundException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;

import static com.dawnrise.school.operations.common.OperationsSupport.clean;

@Service
public class HostelService {
    private static final String MODULE = "HOSTEL";
    private static final String OUTINGS = """
            SELECT o.id,o.allocation_id,a.student_name,b.name block_name,r.room_number,o.reason,o.left_at,
                   o.expected_return_at,o.returned_at,COALESCE(o.returned_at,CURRENT_TIMESTAMP)>o.expected_return_at late
            FROM hostel_outings o
            JOIN hostel_allocations a ON a.id=o.allocation_id AND a.organization_id=o.organization_id
            JOIN hostel_rooms r ON r.id=a.room_id AND r.organization_id=a.organization_id
            JOIN hostel_blocks b ON b.id=r.block_id AND b.organization_id=r.organization_id
            WHERE o.organization_id=:org
            """;

    private final JdbcClient db;
    private final PeopleDirectory people;
    private final OperationsSupport support;

    public HostelService(JdbcClient db, PeopleDirectory people, OperationsSupport support) {
        this.db = db;
        this.people = people;
        this.support = support;
    }

    public List<BlockView> blocks(long org) {
        List<RoomView> rooms = db.sql("""
                SELECT r.id,r.block_id,r.room_number,r.floor,r.beds,r.status,r.version,
                       (SELECT COUNT(*) FROM hostel_allocations a WHERE a.organization_id=r.organization_id
                          AND a.room_id=r.id AND a.vacated_on IS NULL) occupied
                FROM hostel_rooms r WHERE r.organization_id=:org ORDER BY r.block_id,r.room_number,r.id
                """).param("org", org).query(RoomView.class).list();
        return db.sql("SELECT * FROM hostel_blocks WHERE organization_id=:org ORDER BY LOWER(name),id").param("org", org)
                .query((rs, row) -> {
                    long id = rs.getLong("id");
                    return new BlockView(id, rs.getString("name"), rs.getString("residents"), rs.getString("warden_name"),
                            rs.getString("warden_phone"), rs.getLong("version"),
                            rooms.stream().filter(room -> room.blockId() == id).toList());
                }).list();
    }

    @Transactional
    public List<BlockView> saveBlock(OperationsActor actor, Long id, BlockInput input) {
        long org = actor.organizationId();
        if (db.sql("SELECT EXISTS(SELECT 1 FROM hostel_blocks WHERE organization_id=:org AND LOWER(name)=LOWER(:name) AND id<>:id)")
                .param("org", org).param("name", input.name().trim()).param("id", id == null ? 0 : id)
                .query(Boolean.class).single()) {
            throw new IllegalStateException("A hostel block with this name already exists");
        }
        JdbcClient.StatementSpec statement;
        if (id == null) {
            statement = db.sql("""
                    INSERT INTO hostel_blocks(organization_id,name,residents,warden_name,warden_phone)
                    VALUES(:org,:name,:residents,:warden,:phone) RETURNING id
                    """);
        } else {
            requireVersion("hostel_blocks", "Hostel block not found", org, id, input.expectedVersion());
            statement = db.sql("""
                    UPDATE hostel_blocks SET name=:name,residents=:residents,warden_name=:warden,warden_phone=:phone,
                        version=version+1,updated_at=CURRENT_TIMESTAMP WHERE organization_id=:org AND id=:id RETURNING id
                    """).param("id", id);
        }
        long saved = statement.param("org", org).param("name", input.name().trim()).param("residents", input.residents())
                .param("warden", input.wardenName().trim()).param("phone", input.wardenPhone().trim())
                .query(Long.class).single();
        support.audit(actor, MODULE, "BLOCK", saved, id == null ? "CREATED" : "UPDATED", input.name().trim());
        return blocks(org);
    }

    @Transactional
    public List<BlockView> saveRoom(OperationsActor actor, Long id, RoomInput input) {
        long org = actor.organizationId();
        if (!db.sql("SELECT EXISTS(SELECT 1 FROM hostel_blocks WHERE organization_id=:org AND id=:id)").param("org", org)
                .param("id", input.blockId()).query(Boolean.class).single()) {
            throw new IllegalArgumentException("Choose a hostel block from this school");
        }
        if (db.sql("""
                SELECT EXISTS(SELECT 1 FROM hostel_rooms WHERE organization_id=:org AND block_id=:block
                  AND LOWER(room_number)=LOWER(:number) AND id<>:id)
                """).param("org", org).param("block", input.blockId()).param("number", input.roomNumber().trim())
                .param("id", id == null ? 0 : id).query(Boolean.class).single()) {
            throw new IllegalStateException("This block already has a room with that number");
        }
        JdbcClient.StatementSpec statement;
        if (id == null) {
            statement = db.sql("""
                    INSERT INTO hostel_rooms(organization_id,block_id,room_number,floor,beds,status)
                    VALUES(:org,:block,:number,:floor,:beds,:status) RETURNING id
                    """);
        } else {
            requireVersion("hostel_rooms", "Room not found", org, id, input.expectedVersion());
            int occupied = occupied(org, id);
            if (input.beds() < occupied || (occupied > 0 && input.status().equals("CLOSED"))) {
                throw new IllegalStateException("Move the " + occupied + " students in this room first");
            }
            statement = db.sql("""
                    UPDATE hostel_rooms SET block_id=:block,room_number=:number,floor=:floor,beds=:beds,status=:status,
                        version=version+1,updated_at=CURRENT_TIMESTAMP WHERE organization_id=:org AND id=:id RETURNING id
                    """).param("id", id);
        }
        long saved = statement.param("org", org).param("block", input.blockId()).param("number", input.roomNumber().trim())
                .param("floor", clean(input.floor())).param("beds", input.beds()).param("status", input.status())
                .query(Long.class).single();
        support.audit(actor, MODULE, "ROOM", saved, id == null ? "CREATED" : "UPDATED", input.roomNumber().trim());
        return blocks(org);
    }

    public List<ResidentView> residents(long org) {
        return db.sql("""
                SELECT a.id allocation_id,a.student_user_id,a.student_name,r.id room_id,r.room_number,b.name block_name,
                       a.allocated_on,(SELECT o.id FROM hostel_outings o WHERE o.allocation_id=a.id AND o.returned_at IS NULL) open_outing_id
                FROM hostel_allocations a
                JOIN hostel_rooms r ON r.id=a.room_id AND r.organization_id=a.organization_id
                JOIN hostel_blocks b ON b.id=r.block_id AND b.organization_id=r.organization_id
                WHERE a.organization_id=:org AND a.vacated_on IS NULL ORDER BY LOWER(a.student_name),a.id
                """).param("org", org).query(ResidentView.class).list();
    }

    @Transactional
    public List<ResidentView> allocate(OperationsActor actor, AllocationInput input) {
        long org = actor.organizationId();
        PeopleDirectory.Person student = people.requireStudent(org, input.studentUserId());
        RoomLock room = db.sql("SELECT beds,status FROM hostel_rooms WHERE organization_id=:org AND id=:id FOR UPDATE")
                .param("org", org).param("id", input.roomId()).query(RoomLock.class).optional()
                .orElseThrow(() -> new ResourceNotFoundException("Room not found"));
        if (!room.status().equals("AVAILABLE")) {
            throw new IllegalStateException("This room is closed");
        }
        LocalDate today = support.today(org);
        // Moving rooms ends the earlier stay first; a student who is out must be checked in before moving.
        db.sql("""
                SELECT id FROM hostel_allocations WHERE organization_id=:org AND student_user_id=:student
                  AND vacated_on IS NULL FOR UPDATE
                """).param("org", org).param("student", student.userId()).query(Long.class).optional()
                .ifPresent(current -> vacateRow(org, current, today));
        if (occupied(org, input.roomId()) >= room.beds()) {
            throw new IllegalStateException("This room is full");
        }
        long id = db.sql("""
                INSERT INTO hostel_allocations(organization_id,room_id,student_user_id,student_name,allocated_on,created_by_user_id)
                VALUES(:org,:room,:student,:name,:today,:actor) RETURNING id
                """).param("org", org).param("room", input.roomId()).param("student", student.userId())
                .param("name", student.displayName()).param("today", today).param("actor", actor.userId())
                .query(Long.class).single();
        support.audit(actor, MODULE, "ALLOCATION", id, "CREATED", student.displayName());
        return residents(org);
    }

    @Transactional
    public List<ResidentView> vacate(OperationsActor actor, long allocationId) {
        long org = actor.organizationId();
        lockAllocation(org, allocationId);
        vacateRow(org, allocationId, support.today(org));
        support.audit(actor, MODULE, "ALLOCATION", allocationId, "VACATED", null);
        return residents(org);
    }

    public List<OutingView> outings(long org) {
        return db.sql(OUTINGS + " ORDER BY (o.returned_at IS NULL) DESC,o.left_at DESC LIMIT 100").param("org", org)
                .query(OutingView.class).list();
    }

    @Transactional
    public List<OutingView> startOuting(OperationsActor actor, OutingInput input) {
        long org = actor.organizationId();
        lockAllocation(org, input.allocationId());
        if (!input.expectedReturnAt().isAfter(OffsetDateTime.now())) {
            throw new IllegalArgumentException("The expected return must be in the future");
        }
        if (isOut(org, input.allocationId())) {
            throw new IllegalStateException("This student is already out");
        }
        long id = db.sql("""
                INSERT INTO hostel_outings(organization_id,allocation_id,reason,left_at,expected_return_at,recorded_by_user_id)
                VALUES(:org,:allocation,:reason,CURRENT_TIMESTAMP,:expected,:actor) RETURNING id
                """).param("org", org).param("allocation", input.allocationId()).param("reason", input.reason().trim())
                .param("expected", input.expectedReturnAt()).param("actor", actor.userId()).query(Long.class).single();
        support.audit(actor, MODULE, "OUTING", id, "LEFT", null);
        return outings(org);
    }

    @Transactional
    public List<OutingView> endOuting(OperationsActor actor, long id) {
        long org = actor.organizationId();
        int changed = db.sql("""
                UPDATE hostel_outings SET returned_at=CURRENT_TIMESTAMP
                WHERE organization_id=:org AND id=:id AND returned_at IS NULL
                """).param("org", org).param("id", id).update();
        if (changed == 0) {
            throw new IllegalStateException("This student has already been checked in");
        }
        support.audit(actor, MODULE, "OUTING", id, "RETURNED", null);
        return outings(org);
    }

    public Overview overview(long org) {
        return db.sql("""
                SELECT b.beds,b.occupied,GREATEST(b.open_beds-b.occupied,0) available,o.out_now,o.late_now FROM
                  (SELECT COALESCE(SUM(r.beds),0) beds,COALESCE(SUM(r.beds) FILTER(WHERE r.status='AVAILABLE'),0) open_beds,
                     (SELECT COUNT(*) FROM hostel_allocations a WHERE a.organization_id=:org AND a.vacated_on IS NULL) occupied
                   FROM hostel_rooms r WHERE r.organization_id=:org) b,
                  (SELECT COUNT(*) out_now,COUNT(*) FILTER(WHERE expected_return_at<CURRENT_TIMESTAMP) late_now
                   FROM hostel_outings WHERE organization_id=:org AND returned_at IS NULL) o
                """).param("org", org).query(Overview.class).single();
    }

    /** Empty when the student does not live in the hostel. */
    public List<StudentHostel> studentHostel(OperationsActor actor, long student) {
        people.requireSelfOrGuardian(actor, student);
        long org = actor.organizationId();
        return db.sql("""
                SELECT a.id,b.name block_name,r.room_number,r.floor,b.warden_name,b.warden_phone,a.allocated_on
                FROM hostel_allocations a
                JOIN hostel_rooms r ON r.id=a.room_id AND r.organization_id=a.organization_id
                JOIN hostel_blocks b ON b.id=r.block_id AND b.organization_id=r.organization_id
                WHERE a.organization_id=:org AND a.student_user_id=:student AND a.vacated_on IS NULL
                """).param("org", org).param("student", student).query(StayRow.class).list().stream()
                .map(stay -> new StudentHostel(stay.blockName(), stay.roomNumber(), stay.floor(), stay.wardenName(),
                        stay.wardenPhone(), stay.allocatedOn(),
                        db.sql(OUTINGS + " AND o.allocation_id=:allocation ORDER BY o.id DESC LIMIT 20").param("org", org)
                                .param("allocation", stay.id()).query(OutingView.class).list())).toList();
    }

    private void vacateRow(long org, long allocation, LocalDate today) {
        if (isOut(org, allocation)) {
            throw new IllegalStateException("Check this student back in before changing their room");
        }
        db.sql("UPDATE hostel_allocations SET vacated_on=GREATEST(allocated_on,:today) WHERE organization_id=:org AND id=:id")
                .param("today", today).param("org", org).param("id", allocation).update();
    }

    private void lockAllocation(long org, long id) {
        db.sql("SELECT id FROM hostel_allocations WHERE organization_id=:org AND id=:id AND vacated_on IS NULL FOR UPDATE")
                .param("org", org).param("id", id).query(Long.class).optional()
                .orElseThrow(() -> new ResourceNotFoundException("Current hostel resident not found"));
    }

    private boolean isOut(long org, long allocation) {
        return db.sql("""
                SELECT EXISTS(SELECT 1 FROM hostel_outings WHERE organization_id=:org AND allocation_id=:id AND returned_at IS NULL)
                """).param("org", org).param("id", allocation).query(Boolean.class).single();
    }

    private int occupied(long org, long room) {
        return db.sql("SELECT COUNT(*) FROM hostel_allocations WHERE organization_id=:org AND room_id=:room AND vacated_on IS NULL")
                .param("org", org).param("room", room).query(Integer.class).single();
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

    record RoomLock(int beds, String status) {}
    record StayRow(long id, String blockName, String roomNumber, String floor, String wardenName, String wardenPhone,
                   LocalDate allocatedOn) {}
}

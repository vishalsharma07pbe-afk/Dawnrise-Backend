package com.dawnrise.school.operations;

import com.dawnrise.school.operations.admissions.AdmissionDtos.ApplicationDetail;
import com.dawnrise.school.operations.admissions.AdmissionDtos.ApplicationInput;
import com.dawnrise.school.operations.admissions.AdmissionDtos.StatusInput;
import com.dawnrise.school.operations.admissions.AdmissionDtos.StudentLinkInput;
import com.dawnrise.school.operations.admissions.AdmissionService;
import com.dawnrise.school.operations.common.OperationsActor;
import com.dawnrise.school.operations.hostel.HostelDtos;
import com.dawnrise.school.operations.hostel.HostelService;
import com.dawnrise.school.operations.inventory.InventoryDtos;
import com.dawnrise.school.operations.inventory.InventoryService;
import com.dawnrise.school.operations.library.LibraryDtos;
import com.dawnrise.school.operations.library.LibraryService;
import com.dawnrise.school.operations.payroll.PayrollDtos;
import com.dawnrise.school.operations.payroll.PayrollService;
import com.dawnrise.school.operations.transport.TransportDtos;
import com.dawnrise.school.operations.transport.TransportService;
import com.dawnrise.school.school.exception.ResourceNotFoundException;
import org.junit.jupiter.api.Test;
import org.springframework.dao.OptimisticLockingFailureException;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class OperationsModulesPostgresTest extends OperationsPostgresSupport {
    private static final OperationsActor PARENT = new OperationsActor(1, GUARDIAN, List.of());
    private final LocalDate today = LocalDate.now(ZoneId.of("Asia/Kolkata"));

    @Test
    void admissionFollowsItsStagesAndLinksOneStudent() {
        AdmissionService service = bean(AdmissionService.class);
        ApplicationDetail created = service.create(ACTOR, application(null));
        long id = created.application().id();
        assertThatThrownBy(() -> service.changeStatus(ACTOR, id, new StatusInput("CONFIRMED", null, 0)))
                .isInstanceOf(IllegalStateException.class);
        ApplicationDetail current = created;
        for (String status : List.of("APPLIED", "UNDER_REVIEW", "OFFERED", "CONFIRMED")) {
            current = service.changeStatus(ACTOR, id, new StatusInput(status, null, current.application().version()));
        }
        assertThat(current.application().confirmedOn()).isEqualTo(today);
        assertThat(current.nextStatuses()).isEmpty();
        assertThat(current.history()).hasSize(5);
        long version = current.application().version();
        assertThat(service.linkStudent(ACTOR, id, new StudentLinkInput(100, version)).application().studentUserId())
                .isEqualTo(100);
        assertThatThrownBy(() -> service.update(ACTOR, id, application(version)))
                .isInstanceOf(OptimisticLockingFailureException.class);

        ApplicationDetail other = service.create(ACTOR, application(null));
        assertThatThrownBy(() -> service.changeStatus(ACTOR, other.application().id(), new StatusInput("REJECTED", "", 0)))
                .isInstanceOf(IllegalArgumentException.class);
        var overview = service.overview(1);
        assertThat(overview.totalEnquiries()).isEqualTo(2);
        assertThat(overview.conversionRate()).isEqualByComparingTo("100");
        assertThat(overview.months()).hasSize(6).last().satisfies(month -> assertThat(month.admissions()).isEqualTo(1));
        assertThatThrownBy(() -> service.application(2, id)).isInstanceOf(ResourceNotFoundException.class);
        assertThat(service.applications(1, "ENQUIRY", "meera", 0, 10).totalElements()).isEqualTo(1);
    }

    @Test
    void payrollNeedsASecondPersonAndPayslipsAppearOnlyWhenPaid() {
        PayrollService service = bean(PayrollService.class);
        service.saveSalary(ACTOR, salary(200, "30000", null));
        service.saveSalary(ACTOR, salary(201, "20000", null));
        assertThatThrownBy(() -> service.saveSalary(ACTOR, salary(200, "35000", null)))
                .isInstanceOf(OptimisticLockingFailureException.class);

        YearMonth month = YearMonth.from(today);
        PayrollDtos.RunView run = service.createRun(ACTOR, new PayrollDtos.RunInput(month.toString()));
        long id = run.run().id();
        assertThat(run.run().net()).isEqualByComparingTo("48000");
        assertThatThrownBy(() -> service.createRun(ACTOR, new PayrollDtos.RunInput(month.toString())))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> service.createRun(ACTOR, new PayrollDtos.RunInput(month.plusMonths(1).toString())))
                .isInstanceOf(IllegalArgumentException.class);

        PayrollDtos.PayslipView first = run.payslips().getFirst();
        PayrollDtos.AdjustmentInput adjustment = new PayrollDtos.AdjustmentInput(new BigDecimal("1.5"),
                List.of(new PayrollDtos.Component("EARNING", "Bonus", new BigDecimal("500"))), null, run.run().version());
        run = service.adjust(ACTOR, id, first.id(), adjustment);
        BigDecimal unpaid = new BigDecimal("45000").divide(BigDecimal.valueOf(month.lengthOfMonth()), 2, java.math.RoundingMode.HALF_UP);
        assertThat(run.payslips().getFirst().net()).isEqualByComparingTo(new BigDecimal("29500").subtract(unpaid));

        run = service.submit(ACTOR, id, run.run().version());
        long submitted = run.run().version();
        assertThatThrownBy(() -> service.approve(ACTOR, id, submitted)).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("someone other");
        run = service.approve(SECOND, id, submitted);
        OperationsActor staff = new OperationsActor(1, 200, List.of());
        assertThat(service.myPayslips(staff)).isEmpty();
        run = service.markPaid(ACTOR, id, new PayrollDtos.PaidInput(today, "NEFT-1", run.run().version()));
        assertThat(run.run().status()).isEqualTo("PAID");
        assertThat(service.myPayslips(staff)).singleElement().satisfies(slip -> assertThat(slip.lines()).hasSize(4));
        assertThat(service.myPayslips(new OperationsActor(2, 200, List.of()))).isEmpty();
        assertThat(service.overview(1).latestStatus()).isEqualTo("PAID");
    }

    @Test
    void transportRespectsSeatsAndShowsFamiliesOnlyTheirOwnRoute() throws Exception {
        TransportService service = bean(TransportService.class);
        long vehicle = service.saveVehicle(ACTOR, null, vehicle(2, null)).getFirst().id();
        TransportDtos.RouteView route = service.saveRoute(ACTOR, null, route(vehicle, null, null)).getFirst();
        long stop = route.stops().getLast().id();

        AtomicLong student = new AtomicLong(100);
        assertThat(race(6, () -> service.assign(ACTOR, new TransportDtos.AssignmentInput(student.getAndIncrement(), route.id(), stop))))
                .isEqualTo(2);
        assertThatThrownBy(() -> service.saveVehicle(ACTOR, vehicle, vehicle(1, 0L))).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> service.saveRoute(ACTOR, route.id(), route(null, route, 0L)))
                .isInstanceOf(IllegalStateException.class);

        service.assignments(1).forEach(item -> service.endAssignment(ACTOR, item.id()));
        service.assign(ACTOR, new TransportDtos.AssignmentInput(100, route.id(), stop));
        service.assign(ACTOR, new TransportDtos.AssignmentInput(100, route.id(), route.stops().getFirst().id()));
        assertThat(service.assignments(1)).hasSize(1);

        var overview = service.saveTrip(ACTOR, route.id(), new TransportDtos.TripInput("PICKUP", "RUNNING", 1, 10, null, null));
        assertThat(overview.delayed()).isEqualTo(1);
        assertThat(overview.routes().getFirst().nextStop()).isEqualTo("Park");
        assertThatThrownBy(() -> service.saveTrip(ACTOR, route.id(), new TransportDtos.TripInput("PICKUP", "RUNNING", 2, 0, null, null)))
                .isInstanceOf(OptimisticLockingFailureException.class);
        overview = service.saveTrip(ACTOR, route.id(), new TransportDtos.TripInput("DROP", "RUNNING", 0, 0, null, null));
        assertThat(overview.routes().getFirst().nextStop()).isEqualTo("Park");

        assertThat(service.studentTransport(PARENT, 100)).singleElement()
                .satisfies(item -> assertThat(item.stopName()).isEqualTo("Market"));
        assertThatThrownBy(() -> service.studentTransport(PARENT, 101)).isInstanceOf(ResourceNotFoundException.class);
        assertThat(service.saveRoute(ACTOR, route.id(), route(vehicle, route, 0L)).getFirst().stops()).hasSize(2);
        assertThat(service.routes(2)).isEmpty();
    }

    @Test
    void hostelRoomsNeverOverfillAndLateReturnsAreFlagged() throws Exception {
        HostelService service = bean(HostelService.class);
        long block = service.saveBlock(ACTOR, null, new HostelDtos.BlockInput("Sapphire", "BOYS", "R Rao", "9999999999", null))
                .getFirst().id();
        long room = service.saveRoom(ACTOR, null, new HostelDtos.RoomInput(block, "101", "1", 2, "AVAILABLE", null))
                .getFirst().rooms().getFirst().id();
        AtomicLong student = new AtomicLong(100);
        assertThat(race(6, () -> service.allocate(ACTOR, new HostelDtos.AllocationInput(student.getAndIncrement(), room))))
                .isEqualTo(2);
        assertThatThrownBy(() -> service.saveRoom(ACTOR, room, new HostelDtos.RoomInput(block, "101", "1", 1, "AVAILABLE", 0L)))
                .isInstanceOf(IllegalStateException.class);

        long allocation = service.residents(1).getFirst().allocationId();
        long outing = service.startOuting(ACTOR, new HostelDtos.OutingInput(allocation, "Family visit", OffsetDateTime.now().plusHours(2)))
                .getFirst().id();
        assertThatThrownBy(() -> service.startOuting(ACTOR, new HostelDtos.OutingInput(allocation, "Again", OffsetDateTime.now().plusHours(2))))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> service.vacate(ACTOR, allocation)).isInstanceOf(IllegalStateException.class);
        jdbc.update("UPDATE hostel_outings SET left_at=left_at-INTERVAL '5 hours',expected_return_at=expected_return_at-INTERVAL '3 hours'");
        assertThat(service.overview(1)).isEqualTo(new HostelDtos.Overview(2, 2, 0, 1, 1));
        assertThat(service.endOuting(ACTOR, outing).getFirst().late()).isTrue();
        service.vacate(ACTOR, allocation);
        assertThat(service.overview(1).available()).isEqualTo(1);
        assertThatThrownBy(() -> service.vacate(OTHER_SCHOOL, service.residents(1).getFirst().allocationId()))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void libraryLimitsLoansAndFixesTheFineOnReturn() throws Exception {
        LibraryService service = bean(LibraryService.class);
        service.saveSettings(ACTOR, new LibraryDtos.SettingsInput(7, 2, 1, new BigDecimal("2.50"), 0));
        assertThatThrownBy(() -> service.saveSettings(ACTOR, new LibraryDtos.SettingsInput(9, 2, 1, BigDecimal.ONE, 0)))
                .isInstanceOf(OptimisticLockingFailureException.class);
        long scarce = book(service, "One copy", 1);
        AtomicLong student = new AtomicLong(100);
        assertThat(race(5, () -> service.issue(ACTOR, new LibraryDtos.LoanInput(scarce, student.getAndIncrement())))).isEqualTo(1);

        long first = book(service, "First", 5);
        long second = book(service, "Second", 5);
        long third = book(service, "Third", 5);
        LibraryDtos.LoanView loan = service.issue(ACTOR, new LibraryDtos.LoanInput(first, 110));
        assertThat(loan.dueOn()).isEqualTo(today.plusDays(7));
        service.issue(ACTOR, new LibraryDtos.LoanInput(second, 110));
        assertThatThrownBy(() -> service.issue(ACTOR, new LibraryDtos.LoanInput(third, 110)))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("maximum");

        LibraryDtos.LoanView renewed = service.renew(ACTOR, loan.id(), loan.version());
        assertThatThrownBy(() -> service.renew(ACTOR, loan.id(), renewed.version())).isInstanceOf(IllegalStateException.class);
        jdbc.update("UPDATE library_loans SET issued_on=issued_on-20,due_on=? WHERE id=?", today.minusDays(4), loan.id());
        assertThat(service.loans(1, "OVERDUE", "", 0, 10).content()).singleElement()
                .satisfies(item -> assertThat(item.fine()).isEqualByComparingTo("10"));
        LibraryDtos.LoanView returned = service.returnBook(ACTOR, loan.id(), renewed.version());
        assertThat(returned.fine()).isEqualByComparingTo("10");
        assertThat(service.overview(1).unpaidFines()).isEqualByComparingTo("10");
        service.settleFine(ACTOR, loan.id(), new LibraryDtos.FineInput("PAID", returned.version()));
        assertThat(service.overview(1).unpaidFines()).isEqualByComparingTo("0");
        assertThat(service.books(1, "first", 0, 10).content().getFirst().available()).isEqualTo(5);
        assertThat(service.books(2, "", 0, 10).content()).isEmpty();
    }

    @Test
    void inventoryNeverGoesNegativeAndPurchasesNeedASecondPerson() {
        InventoryService service = bean(InventoryService.class);
        long item = service.saveItem(ACTOR, null, new InventoryDtos.ItemInput("Beaker", "LABORATORY", "Lab 1", "pieces", 10, null))
                .getFirst().id();
        service.move(ACTOR, item, new InventoryDtos.MovementInput("RECEIVED", 12, null, 0));
        service.move(ACTOR, item, new InventoryDtos.MovementInput("DAMAGED", 4, null, 1));
        assertThatThrownBy(() -> service.move(ACTOR, item, new InventoryDtos.MovementInput("ISSUED", 9, null, 2)))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("Only 8");
        assertThatThrownBy(() -> service.move(ACTOR, item, new InventoryDtos.MovementInput("COUNTED", 7, null, 2)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(service.overview(1).lowStock()).isEqualTo(1);

        long purchase = service.requestPurchase(ACTOR, new InventoryDtos.PurchaseInput(item, 20, "New term")).getFirst().id();
        assertThatThrownBy(() -> service.decidePurchase(ACTOR, purchase, new InventoryDtos.DecisionInput("APPROVED", null, 0)))
                .isInstanceOf(IllegalStateException.class);
        service.decidePurchase(SECOND, purchase, new InventoryDtos.DecisionInput("APPROVED", null, 0));
        service.receivePurchase(ACTOR, purchase, 1);
        assertThatThrownBy(() -> service.receivePurchase(ACTOR, purchase, 2)).isInstanceOf(IllegalStateException.class);
        assertThat(service.items(1).getFirst().quantity()).isEqualTo(28);
        assertThat(service.movements(1, item)).hasSize(3);
        assertThat(service.movements(2, item)).isEmpty();
        assertThatThrownBy(() -> jdbc.update("DELETE FROM inventory_movements"));
    }

    private ApplicationInput application(Long version) {
        return new ApplicationInput("Meera Nair", LocalDate.of(2018, 4, 2), "FEMALE", "Class 1", "2027-28", "Anil Nair",
                "+91 98765 43210", null, null, "WALK_IN", today, null, version);
    }

    private PayrollDtos.SalaryInput salary(long staff, String basic, Long expected) {
        return new PayrollDtos.SalaryInput(staff, "Teacher", today.minusYears(1),
                List.of(new PayrollDtos.Component("EARNING", "Basic", new BigDecimal(basic)),
                        new PayrollDtos.Component("DEDUCTION", "Provident fund", new BigDecimal("1000"))), expected);
    }

    private static TransportDtos.VehicleInput vehicle(int capacity, Long version) {
        return new TransportDtos.VehicleInput("dl 01 ab 1234", "Bus", capacity, "ACTIVE", null, null, version);
    }

    private static TransportDtos.RouteInput route(Long vehicle, TransportDtos.RouteView current, Long version) {
        Long first = current == null ? null : current.stops().getFirst().id();
        Long last = current == null ? null : current.stops().getLast().id();
        return new TransportDtos.RouteInput("R1", "North", vehicle, "Mohan", "9999999999", null, "ACTIVE",
                List.of(new TransportDtos.StopInput(first, "Market", LocalTime.of(7, 0), LocalTime.of(15, 0)),
                        new TransportDtos.StopInput(last, "Park", LocalTime.of(7, 10), LocalTime.of(14, 50))), version);
    }

    private static long book(LibraryService service, String title, int copies) {
        return service.saveBook(ACTOR, null, new LibraryDtos.BookInput(title, "Author", null, null, null, copies, null)).id();
    }
}

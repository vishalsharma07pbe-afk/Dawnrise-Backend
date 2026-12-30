package com.dawnrise.school.operations.payroll;

import com.dawnrise.school.leave.RecentAuthenticationGuard;
import com.dawnrise.school.operations.common.OperationsActor;
import com.dawnrise.school.operations.payroll.PayrollDtos.*;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1/payroll")
@PreAuthorize("@schoolTenantSecurity.hasOrganization(authentication)")
public class PayrollController {
    private final PayrollService service;
    private final RecentAuthenticationGuard recent;

    public PayrollController(PayrollService service, RecentAuthenticationGuard recent) {
        this.service = service;
        this.recent = recent;
    }

    @GetMapping("/overview")
    @PreAuthorize("hasAuthority('PAYROLL_VIEW')")
    public Overview overview(@AuthenticationPrincipal Jwt jwt) {
        return service.overview(actor(jwt).organizationId());
    }

    @GetMapping("/salaries")
    @PreAuthorize("hasAuthority('PAYROLL_VIEW')")
    public List<SalaryView> salaries(@AuthenticationPrincipal Jwt jwt) {
        return service.salaries(actor(jwt).organizationId());
    }

    @PostMapping("/salaries")
    @PreAuthorize("hasAuthority('PAYROLL_MANAGE')")
    public List<SalaryView> saveSalary(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody SalaryInput input) {
        recent.require(jwt);
        return service.saveSalary(actor(jwt), input);
    }

    @PostMapping("/salaries/{id}/end")
    @PreAuthorize("hasAuthority('PAYROLL_MANAGE')")
    public List<SalaryView> endSalary(@AuthenticationPrincipal Jwt jwt, @PathVariable long id) {
        recent.require(jwt);
        return service.endSalary(actor(jwt), id);
    }

    @GetMapping("/runs")
    @PreAuthorize("hasAuthority('PAYROLL_VIEW')")
    public List<RunSummary> runs(@AuthenticationPrincipal Jwt jwt) {
        return service.runs(actor(jwt).organizationId());
    }

    @GetMapping("/runs/{id}")
    @PreAuthorize("hasAuthority('PAYROLL_VIEW')")
    public RunView run(@AuthenticationPrincipal Jwt jwt, @PathVariable long id) {
        return service.run(actor(jwt).organizationId(), id);
    }

    @PostMapping("/runs")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('PAYROLL_MANAGE')")
    public RunView createRun(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody RunInput input) {
        return service.createRun(actor(jwt), input);
    }

    @PutMapping("/runs/{id}/payslips/{payslipId}")
    @PreAuthorize("hasAuthority('PAYROLL_MANAGE')")
    public RunView adjust(@AuthenticationPrincipal Jwt jwt, @PathVariable long id, @PathVariable long payslipId,
                          @Valid @RequestBody AdjustmentInput input) {
        recent.require(jwt);
        return service.adjust(actor(jwt), id, payslipId, input);
    }

    @PostMapping("/runs/{id}/submit")
    @PreAuthorize("hasAuthority('PAYROLL_MANAGE')")
    public RunView submit(@AuthenticationPrincipal Jwt jwt, @PathVariable long id, @Valid @RequestBody VersionInput input) {
        return service.submit(actor(jwt), id, input.expectedVersion());
    }

    @PostMapping("/runs/{id}/approve")
    @PreAuthorize("hasAuthority('PAYROLL_APPROVE')")
    public RunView approve(@AuthenticationPrincipal Jwt jwt, @PathVariable long id, @Valid @RequestBody VersionInput input) {
        recent.require(jwt);
        return service.approve(actor(jwt), id, input.expectedVersion());
    }

    @PostMapping("/runs/{id}/return")
    @PreAuthorize("hasAuthority('PAYROLL_APPROVE')")
    public RunView returnRun(@AuthenticationPrincipal Jwt jwt, @PathVariable long id, @Valid @RequestBody ReturnInput input) {
        return service.returnRun(actor(jwt), id, input);
    }

    @PostMapping("/runs/{id}/paid")
    @PreAuthorize("hasAuthority('PAYROLL_MANAGE')")
    public RunView markPaid(@AuthenticationPrincipal Jwt jwt, @PathVariable long id, @Valid @RequestBody PaidInput input) {
        recent.require(jwt);
        return service.markPaid(actor(jwt), id, input);
    }

    @PostMapping("/runs/{id}/cancel")
    @PreAuthorize("hasAuthority('PAYROLL_MANAGE')")
    public RunView cancel(@AuthenticationPrincipal Jwt jwt, @PathVariable long id, @Valid @RequestBody ReturnInput input) {
        return service.cancel(actor(jwt), id, input);
    }

    @GetMapping("/payslips/self")
    @PreAuthorize("hasAuthority('PAYSLIP_VIEW_SELF')")
    public List<PayslipView> myPayslips(@AuthenticationPrincipal Jwt jwt) {
        return service.myPayslips(actor(jwt));
    }

    private static OperationsActor actor(Jwt jwt) {
        return OperationsActor.from(jwt);
    }
}

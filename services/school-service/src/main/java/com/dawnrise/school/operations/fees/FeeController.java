package com.dawnrise.school.operations.fees;

import com.dawnrise.school.common.dto.PageResponse;
import com.dawnrise.school.leave.RecentAuthenticationGuard;
import com.dawnrise.school.operations.common.OperationsActor;
import com.dawnrise.school.operations.fees.FeeDtos.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1/fees")
@PreAuthorize("@schoolTenantSecurity.hasOrganization(authentication)")
public class FeeController {
    private final FeeService service;
    private final RecentAuthenticationGuard recent;

    public FeeController(FeeService service, RecentAuthenticationGuard recent) {
        this.service = service;
        this.recent = recent;
    }

    @GetMapping("/overview")
    @PreAuthorize("hasAuthority('FEE_VIEW')")
    public Overview overview(@AuthenticationPrincipal Jwt jwt) {
        return service.overview(actor(jwt).organizationId());
    }

    @GetMapping("/structures")
    @PreAuthorize("hasAuthority('FEE_VIEW')")
    public List<StructureView> structures(@AuthenticationPrincipal Jwt jwt) {
        return service.structures(actor(jwt).organizationId());
    }

    @PostMapping("/structures")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('FEE_MANAGE')")
    public StructureView createStructure(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody StructureInput input) {
        return service.createStructure(actor(jwt), input);
    }

    @PutMapping("/structures/{id}")
    @PreAuthorize("hasAuthority('FEE_MANAGE')")
    public StructureView updateStructure(@AuthenticationPrincipal Jwt jwt, @PathVariable long id,
                                         @Valid @RequestBody StructureInput input) {
        return service.updateStructure(actor(jwt), id, input);
    }

    @PostMapping("/structures/{id}/archive")
    @PreAuthorize("hasAuthority('FEE_MANAGE')")
    public StructureView archiveStructure(@AuthenticationPrincipal Jwt jwt, @PathVariable long id,
                                          @RequestParam long expectedVersion) {
        return service.archiveStructure(actor(jwt), id, expectedVersion);
    }

    @PostMapping("/invoices")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('FEE_MANAGE')")
    public IssueResult issue(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody IssueInput input) {
        return service.issue(actor(jwt), input);
    }

    @GetMapping("/invoices")
    @PreAuthorize("hasAuthority('FEE_VIEW')")
    public PageResponse<InvoiceSummary> invoices(@AuthenticationPrincipal Jwt jwt,
                                                 @RequestParam(defaultValue = "") String status,
                                                 @RequestParam(defaultValue = "") @Size(max = 120) String query,
                                                 @RequestParam(defaultValue = "0") @Min(0) @Max(100000) int page,
                                                 @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return service.invoices(actor(jwt).organizationId(), status, query, page, size);
    }

    @GetMapping("/invoices/{id}")
    @PreAuthorize("hasAuthority('FEE_VIEW')")
    public InvoiceView invoice(@AuthenticationPrincipal Jwt jwt, @PathVariable long id) {
        return service.invoice(actor(jwt).organizationId(), id);
    }

    @GetMapping("/students/{studentUserId}/invoices")
    @PreAuthorize("hasAuthority('FEE_VIEW_SELF')")
    public List<InvoiceView> studentInvoices(@AuthenticationPrincipal Jwt jwt, @PathVariable long studentUserId) {
        return service.studentInvoices(actor(jwt), studentUserId);
    }

    @PostMapping("/invoices/{id}/payments")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('FEE_MANAGE')")
    public InvoiceView recordPayment(@AuthenticationPrincipal Jwt jwt, @PathVariable long id,
                                     @Valid @RequestBody PaymentInput input) {
        return service.recordPayment(actor(jwt), id, input);
    }

    @PostMapping("/invoices/{id}/payments/{paymentId}/reverse")
    @PreAuthorize("hasAuthority('FEE_MANAGE')")
    public InvoiceView reversePayment(@AuthenticationPrincipal Jwt jwt, @PathVariable long id,
                                      @PathVariable long paymentId, @Valid @RequestBody ReversalInput input) {
        recent.require(jwt);
        return service.reversePayment(actor(jwt), id, paymentId, input);
    }

    @PutMapping("/invoices/{id}/concession")
    @PreAuthorize("hasAuthority('FEE_MANAGE')")
    public InvoiceView setConcession(@AuthenticationPrincipal Jwt jwt, @PathVariable long id,
                                     @Valid @RequestBody ConcessionInput input) {
        recent.require(jwt);
        return service.setConcession(actor(jwt), id, input);
    }

    @PostMapping("/invoices/{id}/cancel")
    @PreAuthorize("hasAuthority('FEE_MANAGE')")
    public InvoiceView cancelInvoice(@AuthenticationPrincipal Jwt jwt, @PathVariable long id,
                                     @Valid @RequestBody ReasonInput input) {
        recent.require(jwt);
        return service.cancelInvoice(actor(jwt), id, input);
    }

    private static OperationsActor actor(Jwt jwt) {
        return OperationsActor.from(jwt);
    }
}

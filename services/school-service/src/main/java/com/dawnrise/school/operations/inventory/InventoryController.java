package com.dawnrise.school.operations.inventory;

import com.dawnrise.school.operations.common.OperationsActor;
import com.dawnrise.school.operations.inventory.InventoryDtos.*;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1/inventory")
@PreAuthorize("@schoolTenantSecurity.hasOrganization(authentication)")
public class InventoryController {
    private final InventoryService service;

    public InventoryController(InventoryService service) {
        this.service = service;
    }

    @GetMapping("/overview")
    @PreAuthorize("hasAuthority('INVENTORY_VIEW')")
    public Overview overview(@AuthenticationPrincipal Jwt jwt) {
        return service.overview(actor(jwt).organizationId());
    }

    @GetMapping("/items")
    @PreAuthorize("hasAuthority('INVENTORY_VIEW')")
    public List<ItemView> items(@AuthenticationPrincipal Jwt jwt) {
        return service.items(actor(jwt).organizationId());
    }

    @PostMapping("/items")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('INVENTORY_MANAGE')")
    public List<ItemView> createItem(@AuthenticationPrincipal Jwt jwt,
            @Valid @RequestBody ItemInput input) {
        return service.saveItem(actor(jwt), null, input);
    }

    @PutMapping("/items/{id}")
    @PreAuthorize("hasAuthority('INVENTORY_MANAGE')")
    public List<ItemView> updateItem(@AuthenticationPrincipal Jwt jwt,
            @PathVariable long id,
            @Valid @RequestBody ItemInput input) {
        return service.saveItem(actor(jwt), id, input);
    }

    @GetMapping("/items/{id}/movements")
    @PreAuthorize("hasAuthority('INVENTORY_VIEW')")
    public List<MovementView> movements(@AuthenticationPrincipal Jwt jwt,
            @PathVariable long id) {
        return service.movements(actor(jwt).organizationId(), id);
    }

    @PostMapping("/items/{id}/movements")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('INVENTORY_MANAGE')")
    public List<ItemView> move(@AuthenticationPrincipal Jwt jwt,
            @PathVariable long id,
            @Valid @RequestBody MovementInput input) {
        return service.move(actor(jwt), id, input);
    }

    @GetMapping("/purchases")
    @PreAuthorize("hasAuthority('INVENTORY_VIEW')")
    public List<PurchaseView> purchases(@AuthenticationPrincipal Jwt jwt) {
        return service.purchases(actor(jwt).organizationId());
    }

    @PostMapping("/purchases")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('INVENTORY_MANAGE')")
    public List<PurchaseView> requestPurchase(@AuthenticationPrincipal Jwt jwt,
            @Valid @RequestBody PurchaseInput input) {
        return service.requestPurchase(actor(jwt), input);
    }

    @PostMapping("/purchases/{id}/decision")
    @PreAuthorize("hasAuthority('INVENTORY_APPROVE')")
    public List<PurchaseView> decidePurchase(@AuthenticationPrincipal Jwt jwt,
            @PathVariable long id,
            @Valid @RequestBody DecisionInput input) {
        return service.decidePurchase(actor(jwt), id, input);
    }

    @PostMapping("/purchases/{id}/receive")
    @PreAuthorize("hasAuthority('INVENTORY_MANAGE')")
    public List<PurchaseView> receivePurchase(@AuthenticationPrincipal Jwt jwt,
            @PathVariable long id,
            @Valid @RequestBody VersionInput input) {
        return service.receivePurchase(actor(jwt), id, input.expectedVersion());
    }

    private static OperationsActor actor(Jwt jwt) {
        return OperationsActor.from(jwt);
    }
}

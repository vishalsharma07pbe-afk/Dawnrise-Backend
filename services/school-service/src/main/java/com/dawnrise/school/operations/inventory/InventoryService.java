package com.dawnrise.school.operations.inventory;

import com.dawnrise.school.operations.common.OperationsActor;
import com.dawnrise.school.operations.common.OperationsSupport;
import com.dawnrise.school.operations.inventory.InventoryDtos.*;
import com.dawnrise.school.school.exception.ResourceNotFoundException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

import static com.dawnrise.school.operations.common.OperationsSupport.clean;

@Service
public class InventoryService {
    private static final String MODULE = "INVENTORY";
    private static final String PURCHASES = """
            SELECT p.id,p.item_id,i.name item_name,i.unit,p.quantity,p.reason,p.status,p.requested_by_user_id,
                   p.decided_by_user_id,p.decision_note,p.created_at,p.version
            FROM inventory_purchase_requests p JOIN inventory_items i ON i.id=p.item_id AND i.organization_id=p.organization_id
            WHERE p.organization_id=:org
            """;

    private final JdbcClient db;
    private final OperationsSupport support;

    public InventoryService(JdbcClient db, OperationsSupport support) {
        this.db = db;
        this.support = support;
    }

    public List<ItemView> items(long org) {
        return db.sql("SELECT * FROM inventory_items WHERE organization_id=:org ORDER BY LOWER(name),LOWER(location),id")
                .param("org", org).query(ItemView.class).list();
    }

    @Transactional
    public List<ItemView> saveItem(OperationsActor actor, Long id, ItemInput input) {
        long org = actor.organizationId();
        if (db.sql("""
                SELECT EXISTS(SELECT 1 FROM inventory_items WHERE organization_id=:org AND LOWER(name)=LOWER(:name)
                  AND LOWER(location)=LOWER(:location) AND id<>:id)
                """).param("org", org).param("name", input.name().trim()).param("location", input.location().trim())
                .param("id", id == null ? 0 : id).query(Boolean.class).single()) {
            throw new IllegalStateException("This item is already listed at that location");
        }
        JdbcClient.StatementSpec statement;
        if (id == null) {
            statement = db.sql("""
                    INSERT INTO inventory_items(organization_id,name,category,location,unit,minimum_quantity)
                    VALUES(:org,:name,:category,:location,:unit,:minimum) RETURNING id
                    """);
        } else {
            if (input.expectedVersion() == null) {
                throw new IllegalArgumentException("The current version is required");
            }
            OperationsSupport.requireVersion(lock(org, id).version(), input.expectedVersion());
            statement = db.sql("""
                    UPDATE inventory_items SET name=:name,category=:category,location=:location,unit=:unit,
                        minimum_quantity=:minimum,version=version+1,updated_at=CURRENT_TIMESTAMP
                    WHERE organization_id=:org AND id=:id RETURNING id
                    """).param("id", id);
        }
        long saved = statement.param("org", org).param("name", input.name().trim()).param("category", input.category())
                .param("location", input.location().trim()).param("unit", input.unit().trim())
                .param("minimum", input.minimumQuantity()).query(Long.class).single();
        support.audit(actor, MODULE, "ITEM", saved, id == null ? "CREATED" : "UPDATED", input.name().trim());
        return items(org);
    }

    public List<MovementView> movements(long org, long item) {
        return db.sql("SELECT * FROM inventory_movements WHERE organization_id=:org AND item_id=:item ORDER BY id DESC LIMIT 100")
                .param("org", org).param("item", item).query(MovementView.class).list();
    }

    @Transactional
    public List<ItemView> move(OperationsActor actor, long id, MovementInput input) {
        ItemView item = lock(actor.organizationId(), id);
        OperationsSupport.requireVersion(item.version(), input.expectedVersion());
        apply(actor, item, input.kind(), input.quantity(), clean(input.note()));
        return items(actor.organizationId());
    }

    private void apply(OperationsActor actor, ItemView item, String kind, int amount, String note) {
        if (amount == 0 && !kind.equals("COUNTED")) {
            throw new IllegalArgumentException("Enter a quantity of at least 1");
        }
        if (note == null && (kind.equals("COUNTED") || kind.equals("WRITTEN_OFF"))) {
            throw new IllegalArgumentException("Add a note explaining this change");
        }
        int quantity = item.quantity();
        int damaged = item.damaged();
        switch (kind) {
            case "RECEIVED", "RETURNED" -> quantity = Math.addExact(quantity, amount);
            case "ISSUED" -> quantity -= amount;
            case "DAMAGED" -> { quantity -= amount; damaged += amount; }
            case "REPAIRED" -> { quantity += amount; damaged -= amount; }
            case "WRITTEN_OFF" -> damaged -= amount;
            case "COUNTED" -> quantity = amount;
            default -> throw new IllegalArgumentException("Unknown stock change");
        }
        if (quantity < 0) {
            throw new IllegalStateException("Only " + item.quantity() + " " + item.unit() + " are in stock");
        }
        if (damaged < 0) {
            throw new IllegalStateException("Only " + item.damaged() + " " + item.unit() + " are marked as damaged");
        }
        db.sql("""
                UPDATE inventory_items SET quantity=:quantity,damaged=:damaged,version=version+1,updated_at=CURRENT_TIMESTAMP
                WHERE organization_id=:org AND id=:id
                """).param("quantity", quantity).param("damaged", damaged).param("org", actor.organizationId())
                .param("id", item.id()).update();
        db.sql("""
                INSERT INTO inventory_movements(organization_id,item_id,kind,quantity,quantity_after,damaged_after,note,actor_user_id)
                VALUES(:org,:item,:kind,:amount,:quantity,:damaged,:note,:actor)
                """).param("org", actor.organizationId()).param("item", item.id()).param("kind", kind).param("amount", amount)
                .param("quantity", quantity).param("damaged", damaged).param("note", note).param("actor", actor.userId())
                .update();
    }

    public List<PurchaseView> purchases(long org) {
        return db.sql(PURCHASES + " ORDER BY (p.status IN ('REQUESTED','APPROVED')) DESC,p.id DESC LIMIT 200")
                .param("org", org).query(PurchaseView.class).list();
    }

    @Transactional
    public List<PurchaseView> requestPurchase(OperationsActor actor, PurchaseInput input) {
        lock(actor.organizationId(), input.itemId());
        long id = db.sql("""
                INSERT INTO inventory_purchase_requests(organization_id,item_id,quantity,reason,requested_by_user_id)
                VALUES(:org,:item,:quantity,:reason,:actor) RETURNING id
                """).param("org", actor.organizationId()).param("item", input.itemId()).param("quantity", input.quantity())
                .param("reason", input.reason().trim()).param("actor", actor.userId()).query(Long.class).single();
        support.audit(actor, MODULE, "PURCHASE", id, "REQUESTED", null);
        return purchases(actor.organizationId());
    }

    @Transactional
    public List<PurchaseView> decidePurchase(OperationsActor actor, long id, DecisionInput input) {
        PurchaseView purchase = lockPurchase(actor.organizationId(), id, input.expectedVersion(), "REQUESTED");
        if (purchase.requestedByUserId() == actor.userId()) {
            throw new IllegalStateException("A purchase must be approved by someone other than the person who asked for it");
        }
        String note = clean(input.note());
        if (input.decision().equals("REJECTED") && note == null) {
            throw new IllegalArgumentException("Give a reason for rejecting this request");
        }
        db.sql("""
                UPDATE inventory_purchase_requests SET status=:status,decided_by_user_id=:actor,decision_note=:note,
                    version=version+1,updated_at=CURRENT_TIMESTAMP WHERE organization_id=:org AND id=:id
                """).param("status", input.decision()).param("actor", actor.userId()).param("note", note)
                .param("org", actor.organizationId()).param("id", id).update();
        support.audit(actor, MODULE, "PURCHASE", id, input.decision(), note);
        return purchases(actor.organizationId());
    }

    /** Marks the order as delivered and adds it to stock in one step. */
    @Transactional
    public List<PurchaseView> receivePurchase(OperationsActor actor, long id, long expectedVersion) {
        long org = actor.organizationId();
        PurchaseView purchase = lockPurchase(org, id, expectedVersion, "APPROVED");
        apply(actor, lock(org, purchase.itemId()), "RECEIVED", purchase.quantity(), "Purchase request " + id);
        db.sql("""
                UPDATE inventory_purchase_requests SET status='RECEIVED',version=version+1,updated_at=CURRENT_TIMESTAMP
                WHERE organization_id=:org AND id=:id
                """).param("org", org).param("id", id).update();
        support.audit(actor, MODULE, "PURCHASE", id, "RECEIVED", null);
        return purchases(org);
    }

    public Overview overview(long org) {
        List<ItemView> attention = db.sql("""
                SELECT * FROM inventory_items WHERE organization_id=:org AND (quantity<minimum_quantity OR quantity=0 OR damaged>0)
                ORDER BY (quantity=0) DESC,(quantity<minimum_quantity) DESC,LOWER(name),id LIMIT 50
                """).param("org", org).query(ItemView.class).list();
        Counts counts = db.sql("""
                SELECT COUNT(*) items,COUNT(*) FILTER(WHERE quantity>0 AND quantity<minimum_quantity) low_stock,
                       COUNT(*) FILTER(WHERE quantity=0) out_of_stock,COALESCE(SUM(damaged),0) damaged,
                       (SELECT COUNT(*) FROM inventory_purchase_requests WHERE organization_id=:org
                          AND status IN ('REQUESTED','APPROVED')) purchase_requests
                FROM inventory_items WHERE organization_id=:org
                """).param("org", org).query(Counts.class).single();
        return new Overview(counts.items(), counts.lowStock(), counts.outOfStock(), counts.damaged(),
                counts.purchaseRequests(), attention);
    }

    private ItemView lock(long org, long id) {
        return db.sql("SELECT * FROM inventory_items WHERE organization_id=:org AND id=:id FOR UPDATE").param("org", org)
                .param("id", id).query(ItemView.class).optional()
                .orElseThrow(() -> new ResourceNotFoundException("Item not found"));
    }

    private PurchaseView lockPurchase(long org, long id, long expectedVersion, String status) {
        PurchaseView purchase = db.sql(PURCHASES + " AND p.id=:id FOR UPDATE OF p").param("org", org).param("id", id)
                .query(PurchaseView.class).optional()
                .orElseThrow(() -> new ResourceNotFoundException("Purchase request not found"));
        OperationsSupport.requireVersion(purchase.version(), expectedVersion);
        if (!purchase.status().equals(status)) {
            throw new IllegalStateException("This purchase request has already moved on. Reload it and try again.");
        }
        return purchase;
    }

    record Counts(long items, long lowStock, long outOfStock, long damaged, long purchaseRequests) {}
}

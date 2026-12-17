package com.volna.labcare.api;

import com.volna.labcare.security.LabCarePrincipal;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/inventory")
public class InventoryController {

    private final JdbcTemplate jdbc;

    public InventoryController(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public record ItemRequest(
        @NotBlank String sku, @NotBlank String name, @NotBlank String unit,
        BigDecimal reorderLevel
    ) {}

    public record ReceiveRequest(
        UUID itemId, UUID supplierId, @NotBlank String batchNumber,
        LocalDate expiryDate, @Positive BigDecimal quantity, BigDecimal unitCost
    ) {}

    public record SupplierRequest(
        @NotBlank String name, String gstin, String phone, String email, String address
    ) {}

    @GetMapping("/items")
    public List<Map<String, Object>> items(@AuthenticationPrincipal LabCarePrincipal principal) {
        return jdbc.queryForList(
            "SELECT id, sku, name, unit, reorder_level, active FROM inventory_items WHERE tenant_id = ? AND deleted_at IS NULL ORDER BY name",
            principal.tenantId()
        );
    }

    @PostMapping("/items")
    public Map<String, Object> createItem(
        @AuthenticationPrincipal LabCarePrincipal principal,
        @Valid @RequestBody ItemRequest request
    ) {
        UUID id = jdbc.queryForObject(
            "INSERT INTO inventory_items(tenant_id, branch_id, sku, name, unit, reorder_level) VALUES (?, ?, upper(?), ?, ?, ?) RETURNING id",
            UUID.class, principal.tenantId(), principal.branchId(), request.sku(),
            request.name(), request.unit(),
            request.reorderLevel() == null ? BigDecimal.ZERO : request.reorderLevel()
        );
        return Map.of("id", id.toString());
    }

    @GetMapping("/suppliers")
    public List<Map<String, Object>> suppliers(@AuthenticationPrincipal LabCarePrincipal principal) {
        return jdbc.queryForList(
            "SELECT id, name, gstin, phone, email, address, active FROM suppliers WHERE tenant_id = ? AND deleted_at IS NULL ORDER BY name",
            principal.tenantId()
        );
    }

    @PostMapping("/suppliers")
    public Map<String, Object> createSupplier(
        @AuthenticationPrincipal LabCarePrincipal principal,
        @Valid @RequestBody SupplierRequest request
    ) {
        UUID id = jdbc.queryForObject(
            "INSERT INTO suppliers(tenant_id, name, gstin, phone, email, address) VALUES (?, ?, ?, ?, ?, ?) RETURNING id",
            UUID.class, principal.tenantId(), request.name(), request.gstin(), request.phone(), request.email(), request.address()
        );
        return Map.of("id", id.toString());
    }

    @PostMapping("/receive")
    @Transactional
    public Map<String, Object> receive(
        @AuthenticationPrincipal LabCarePrincipal principal,
        @Valid @RequestBody ReceiveRequest request
    ) {
        UUID batchId = jdbc.queryForObject(
            """
            INSERT INTO stock_batches(tenant_id, branch_id, item_id, supplier_id, batch_number, expiry_date, quantity, unit_cost)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?)
            RETURNING id
            """,
            UUID.class, principal.tenantId(), principal.branchId(), request.itemId(),
            request.supplierId(), request.batchNumber(), request.expiryDate(), request.quantity(),
            request.unitCost() == null ? BigDecimal.ZERO : request.unitCost()
        );
        jdbc.update(
            "INSERT INTO stock_movements(tenant_id, branch_id, item_id, batch_id, movement_type, quantity, reason, actor_id) VALUES (?, ?, ?, ?, 'IN', ?, 'Stock received', ?)",
            principal.tenantId(), principal.branchId(), request.itemId(), batchId, request.quantity(), principal.userId()
        );
        return Map.of("batchId", batchId.toString());
    }
}

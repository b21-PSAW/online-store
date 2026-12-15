package comp5348.deliveryco.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;

/** One pickup point of a delivery: collect {@code quantity} units from {@code warehouseId}. */
@Embeddable
public class Pickup {

    @Column(name = "warehouse_id", nullable = false)
    private Long warehouseId;

    @Column(name = "warehouse_address", nullable = false)
    private String warehouseAddress;

    @Column(nullable = false)
    private int quantity;

    protected Pickup() {
    }

    public Pickup(Long warehouseId, String warehouseAddress, int quantity) {
        this.warehouseId = warehouseId;
        this.warehouseAddress = warehouseAddress;
        this.quantity = quantity;
    }

    public Long getWarehouseId() { return warehouseId; }
    public String getWarehouseAddress() { return warehouseAddress; }
    public int getQuantity() { return quantity; }
}

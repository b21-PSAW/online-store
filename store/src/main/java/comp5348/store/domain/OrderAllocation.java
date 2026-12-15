package comp5348.store.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

/**
 * How many units of an order come from which warehouse (an order may be split across warehouses).
 * Used to release reservations on cancel, finalise stock on REQUEST_RECEIVED,
 * and to tell DeliveryCo where to pick up.
 */
@Entity
@Table(name = "order_allocations")
public class OrderAllocation {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "order_id")
    private Order order;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "warehouse_id")
    private Warehouse warehouse;

    @Column(nullable = false)
    private int quantity;

    protected OrderAllocation() {
    }

    public OrderAllocation(Order order, Warehouse warehouse, int quantity) {
        this.order = order;
        this.warehouse = warehouse;
        this.quantity = quantity;
    }

    public Long getId() { return id; }
    public Order getOrder() { return order; }
    public Warehouse getWarehouse() { return warehouse; }
    public int getQuantity() { return quantity; }
}

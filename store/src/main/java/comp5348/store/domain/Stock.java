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
import jakarta.persistence.UniqueConstraint;
import jakarta.persistence.Version;

/**
 * Quantity of one product in one warehouse.
 * <ul>
 *   <li>{@code available}: free to sell</li>
 *   <li>{@code reserved}: held for orders that are not finalised yet</li>
 * </ul>
 * reserve: available → reserved (at order time)<br>
 * release: reserved → available (cancel / payment failure)<br>
 * finalise: reserved → gone (when DeliveryCo reports REQUEST_RECEIVED)
 */
@Entity
@Table(name = "stock",
        uniqueConstraints = @UniqueConstraint(columnNames = {"warehouse_id", "product_id"}))
public class Stock {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "warehouse_id")
    private Warehouse warehouse;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "product_id")
    private Product product;

    @Column(nullable = false)
    private int available;

    @Column(nullable = false)
    private int reserved;

    /** Optimistic lock: two concurrent orders can't both reserve the same units. */
    @Version
    private Long version;

    protected Stock() {
    }

    public Stock(Warehouse warehouse, Product product, int available) {
        this.warehouse = warehouse;
        this.product = product;
        this.available = available;
        this.reserved = 0;
    }

    public void reserve(int quantity) {
        requirePositive(quantity);
        if (quantity > available) {
            throw new IllegalStateException("Cannot reserve " + quantity + ", only " + available + " available");
        }
        available -= quantity;
        reserved += quantity;
    }

    public void release(int quantity) {
        requirePositive(quantity);
        if (quantity > reserved) {
            throw new IllegalStateException("Cannot release " + quantity + ", only " + reserved + " reserved");
        }
        reserved -= quantity;
        available += quantity;
    }

    public void finalise(int quantity) {
        requirePositive(quantity);
        if (quantity > reserved) {
            throw new IllegalStateException("Cannot finalise " + quantity + ", only " + reserved + " reserved");
        }
        reserved -= quantity;
    }

    private static void requirePositive(int quantity) {
        if (quantity <= 0) {
            throw new IllegalArgumentException("Quantity must be positive: " + quantity);
        }
    }

    public Long getId() { return id; }
    public Warehouse getWarehouse() { return warehouse; }
    public Product getProduct() { return product; }
    public int getAvailable() { return available; }
    public int getReserved() { return reserved; }
    public Long getVersion() { return version; }
}

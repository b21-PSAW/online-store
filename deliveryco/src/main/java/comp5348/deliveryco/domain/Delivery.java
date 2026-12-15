package comp5348.deliveryco.domain;

import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * A delivery job for one Store order. {@code orderId} is unique, so a duplicate delivery.requested
 * message for the same order is detected (DeliveryCo's idempotent consumer).
 */
@Entity
@Table(name = "deliveries")
public class Delivery {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "order_id", nullable = false, unique = true)
    private Long orderId;

    @Column(name = "recipient_name", nullable = false)
    private String recipientName;

    @Column(name = "recipient_email", nullable = false)
    private String recipientEmail;

    @Column(name = "product_name")
    private String productName;

    @ElementCollection
    @CollectionTable(name = "delivery_pickups", joinColumns = @JoinColumn(name = "delivery_id"))
    private List<Pickup> pickups = new ArrayList<>();

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    private DeliveryStatus status;

    @Column(name = "status_event_id", length = 36)
    private String statusEventId;

    @Column(name = "status_published_at")
    private Instant statusPublishedAt;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Version
    private Long version;

    protected Delivery() {
    }

    public Delivery(Long orderId, String recipientName, String recipientEmail, String productName, List<Pickup> pickups) {
        this.orderId = orderId;
        this.recipientName = recipientName;
        this.recipientEmail = recipientEmail;
        this.productName = productName;
        this.pickups = new ArrayList<>(pickups);
        this.status = DeliveryStatus.REQUEST_RECEIVED;
        this.statusEventId = UUID.randomUUID().toString();
    }

    public void setStatus(DeliveryStatus status) { this.status = status; }
    public void setStatusEventId(String statusEventId) { this.statusEventId = statusEventId; }
    public void setStatusPublishedAt(Instant statusPublishedAt) { this.statusPublishedAt = statusPublishedAt; }

    public Long getId() { return id; }
    public Long getOrderId() { return orderId; }
    public String getRecipientName() { return recipientName; }
    public String getRecipientEmail() { return recipientEmail; }
    public String getProductName() { return productName; }
    public List<Pickup> getPickups() { return pickups; }
    public DeliveryStatus getStatus() { return status; }
    public String getStatusEventId() { return statusEventId; }
    public Instant getStatusPublishedAt() { return statusPublishedAt; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
    public Long getVersion() { return version; }
}

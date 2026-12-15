package comp5348.deliveryco.repository;

import comp5348.deliveryco.domain.Delivery;
import comp5348.deliveryco.domain.DeliveryStatus;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface DeliveryRepository extends JpaRepository<Delivery, Long> {

    Optional<Delivery> findByOrderId(Long orderId);

    /** Deliveries still in progress — e.g. to resume the simulation after a DeliveryCo restart. */
    List<Delivery> findByStatusIn(List<DeliveryStatus> statuses);
}

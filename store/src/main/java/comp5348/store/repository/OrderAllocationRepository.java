package comp5348.store.repository;

import comp5348.store.domain.OrderAllocation;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface OrderAllocationRepository extends JpaRepository<OrderAllocation, Long> {
    List<OrderAllocation> findByOrder_Id(Long orderId);
}

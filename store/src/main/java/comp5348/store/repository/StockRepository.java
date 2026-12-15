package comp5348.store.repository;

import comp5348.store.domain.Stock;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface StockRepository extends JpaRepository<Stock, Long> {

    /** All warehouses holding this product, largest available first (fewest warehouses per order). */
    List<Stock> findByProduct_IdOrderByAvailableDesc(Long productId);

    Optional<Stock> findByWarehouse_IdAndProduct_Id(Long warehouseId, Long productId);
}

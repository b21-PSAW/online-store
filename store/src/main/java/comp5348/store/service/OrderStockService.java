package comp5348.store.service;

import comp5348.store.domain.Order;
import comp5348.store.domain.OrderAllocation;
import comp5348.store.domain.Stock;
import comp5348.store.repository.OrderAllocationRepository;
import comp5348.store.repository.StockRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Stock operations for one order. All methods must run inside the caller's transaction.
 * Concurrent changes to the same stock row are caught by {@code Stock}'s optimistic lock.
 */
@Component
public class OrderStockService {

    private static final Logger log = LoggerFactory.getLogger(OrderStockService.class);

    private final StockRepository stock;
    private final OrderAllocationRepository allocations;

    public OrderStockService(StockRepository stock, OrderAllocationRepository allocations) {
        this.stock = stock;
        this.allocations = allocations;
    }

    /**
     * Reserves {@code order.quantity} units, taking from the warehouses with the most stock first
     * (fewest warehouses per order), and records one {@link OrderAllocation} per warehouse used.
     *
     * @throws OrderService.InsufficientStockException if all warehouses together don't have enough;
     *                                                 the caller's transaction then rolls back (no order created)
     */
    public List<OrderAllocation> reserve(Order order) {
        long productId = order.getProduct().getId();
        int requested = order.getQuantity();
        List<Stock> rows = stock.findByProduct_IdOrderByAvailableDesc(productId);

        int totalAvailable = rows.stream().mapToInt(Stock::getAvailable).sum();
        if (totalAvailable < requested) {
            log.info("Rejecting order: product {} requested {}, available {}", productId, requested, totalAvailable);
            throw new OrderService.InsufficientStockException(productId, requested, totalAvailable);
        }

        int remaining = requested;
        List<OrderAllocation> result = new java.util.ArrayList<>();
        for (Stock row : rows) {
            if (remaining == 0) {
                break;
            }
            int take = Math.min(row.getAvailable(), remaining);
            if (take == 0) {
                continue;
            }
            row.reserve(take);
            result.add(allocations.save(new OrderAllocation(order, row.getWarehouse(), take)));
            remaining -= take;
            log.info("Reserved {} x product {} at warehouse {}", take, productId, row.getWarehouse().getName());
        }
        return result;
    }

    /** Returns this order's reserved units to {@code available} (cancel / payment failure). */
    public void release(Order order) {
        for (OrderAllocation a : allocations.findByOrder_Id(order.getId())) {
            stockRow(a, order).release(a.getQuantity());
            log.info("Released {} reserved units at warehouse {}", a.getQuantity(), a.getWarehouse().getName());
        }
    }

    /** Removes this order's reserved units for good (DeliveryCo reported REQUEST_RECEIVED). */
    public void finalise(Order order) {
        for (OrderAllocation a : allocations.findByOrder_Id(order.getId())) {
            stockRow(a, order).finalise(a.getQuantity());
            log.info("Finalised {} units at warehouse {}", a.getQuantity(), a.getWarehouse().getName());
        }
    }

    private Stock stockRow(OrderAllocation a, Order order) {
        return stock.findByWarehouse_IdAndProduct_Id(a.getWarehouse().getId(), order.getProduct().getId())
                .orElseThrow(() -> new IllegalStateException("No stock row for allocation " + a.getId()));
    }
}

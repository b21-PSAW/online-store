package comp5348.store.web.order;

import comp5348.store.service.OrderService;
import comp5348.store.service.OrderView;
import comp5348.store.web.ApiError;
import comp5348.store.web.ApiSecurityInterceptor;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.util.List;

@RestController
@RequestMapping("/api/orders")
public class OrderController {

    private final OrderService orders;

    public OrderController(OrderService orders) {
        this.orders = orders;
    }

    @PostMapping
    public ResponseEntity<?> placeOrder(
            HttpServletRequest servletRequest,
            @Valid @RequestBody PlaceOrderRequest request) {
        long userId = authenticatedUserId(servletRequest);
        try {
            OrderView order = orders.placeOrder(userId, request.productId(), request.quantity());
            return ResponseEntity.created(URI.create("/api/orders/" + order.id())).body(order);
        } catch (ObjectOptimisticLockingFailureException exception) {
            // TODO Replace this temporary mapping when A introduces a stable OrderConflictException.
            return ResponseEntity.status(HttpStatus.CONFLICT)
                    .body(new ApiError(HttpStatus.CONFLICT.value(), "ORDER_CONFLICT",
                            "Order could not be placed due to concurrent stock updates."));
        }
    }

    @GetMapping
    public List<OrderView> listOrders(HttpServletRequest request) {
        return orders.listOrders(authenticatedUserId(request));
    }

    @GetMapping("/{id}")
    public OrderView getOrder(
            HttpServletRequest request,
            @PathVariable long id) {
        return orders.getOrder(authenticatedUserId(request), id);
    }

    @PostMapping("/{id}/cancel")
    public OrderView cancelOrder(
            HttpServletRequest request,
            @PathVariable long id) {
        return orders.cancelOrder(authenticatedUserId(request), id);
    }

    private static long authenticatedUserId(HttpServletRequest request) {
        return (long) request.getAttribute(ApiSecurityInterceptor.REQUEST_USER_ID);
    }
}

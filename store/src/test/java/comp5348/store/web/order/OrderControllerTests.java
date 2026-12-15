package comp5348.store.web.order;

import comp5348.store.domain.FailureReason;
import comp5348.store.domain.OrderStatus;
import comp5348.store.domain.PaymentStatus;
import comp5348.store.repository.UserRepository;
import comp5348.store.service.OrderService;
import comp5348.store.service.OrderView;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class OrderControllerTests {

    private static final String CUSTOMER_LOGIN = """
            {"username":"customer","password":"COMP5348"}
            """;
    private static final String ALICE_LOGIN = """
            {"username":"alice","password":"alice123"}
            """;
    private static final String REQUESTED_WITH = "X-Requested-With";
    private static final String XML_HTTP_REQUEST = "XMLHttpRequest";
    private static final String TRUSTED_ORIGIN = "http://localhost:5173";

    @Autowired MockMvc mockMvc;
    @Autowired UserRepository users;
    @MockitoBean OrderService orderService;

    private long customerId;
    private long aliceId;

    @BeforeEach
    void findSeededUsers() {
        customerId = users.findByUsername("customer").orElseThrow().getId();
        aliceId = users.findByUsername("alice").orElseThrow().getId();
    }

    @Test
    void successfulPlacementReturns201LocationAndCompleteOrderView() throws Exception {
        OrderView order = order(42L, OrderStatus.STOCK_RESERVED, PaymentStatus.NONE, null, true);
        when(orderService.placeOrder(customerId, 7L, 2)).thenReturn(order);

        mockMvc.perform(post("/api/orders")
                        .session(authenticatedSession(CUSTOMER_LOGIN))
                        .header(REQUESTED_WITH, XML_HTTP_REQUEST)
                        .header("Origin", TRUSTED_ORIGIN)
                        .contentType("application/json")
                        .content("""
                                {"productId":7,"quantity":2}
                                """))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", "/api/orders/42"))
                .andExpect(jsonPath("$.id").value(42))
                .andExpect(jsonPath("$.productId").value(7))
                .andExpect(jsonPath("$.productName").value("Wireless Mouse"))
                .andExpect(jsonPath("$.quantity").value(2))
                .andExpect(jsonPath("$.unitPrice").value(29.90))
                .andExpect(jsonPath("$.totalAmount").value(59.80))
                .andExpect(jsonPath("$.status").value("STOCK_RESERVED"))
                .andExpect(jsonPath("$.paymentStatus").value("NONE"))
                .andExpect(jsonPath("$.failureReason").isEmpty())
                .andExpect(jsonPath("$.cancellable").value(true))
                .andExpect(jsonPath("$.createdAt").value("2026-10-22T01:00:00Z"))
                .andExpect(jsonPath("$.updatedAt").value("2026-10-22T01:01:00Z"));

        verify(orderService).placeOrder(customerId, 7L, 2);
    }

    @Test
    void invalidProductIdOrQuantityReturns400() throws Exception {
        MockHttpSession session = authenticatedSession(CUSTOMER_LOGIN);
        List<String> invalidRequests = List.of(
                "{}",
                "{\"productId\":0,\"quantity\":1}",
                "{\"productId\":7,\"quantity\":0}",
                "{\"productId\":-1,\"quantity\":1}");

        for (String request : invalidRequests) {
            mockMvc.perform(post("/api/orders")
                            .session(session)
                            .header(REQUESTED_WITH, XML_HTTP_REQUEST)
                            .contentType("application/json")
                            .content(request))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.status").value(400))
                    .andExpect(jsonPath("$.code").value("BAD_REQUEST"));
        }

        verifyNoInteractions(orderService);
    }

    @Test
    void insufficientStockReturns409() throws Exception {
        when(orderService.placeOrder(customerId, 7L, 999))
                .thenThrow(new OrderService.InsufficientStockException(7L, 999, 10));

        mockMvc.perform(post("/api/orders")
                        .session(authenticatedSession(CUSTOMER_LOGIN))
                        .header(REQUESTED_WITH, XML_HTTP_REQUEST)
                        .contentType("application/json")
                        .content("""
                                {"productId":7,"quantity":999}
                                """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.code").value("INSUFFICIENT_STOCK"));
    }

    @Test
    void listOrdersUsesOnlyTheAuthenticatedUserId() throws Exception {
        when(orderService.listOrders(customerId)).thenReturn(List.of(
                order(42L, OrderStatus.STOCK_RESERVED, PaymentStatus.NONE, null, true)));
        when(orderService.listOrders(aliceId)).thenReturn(List.of(
                order(77L, OrderStatus.DELIVERED, PaymentStatus.PAID, null, false)));

        mockMvc.perform(get("/api/orders").session(authenticatedSession(CUSTOMER_LOGIN)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(42));
        mockMvc.perform(get("/api/orders").session(authenticatedSession(ALICE_LOGIN)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(77));

        verify(orderService).listOrders(customerId);
        verify(orderService).listOrders(aliceId);
    }

    @Test
    void getOwnOrderSucceedsAndAnotherUsersOrderReturns404() throws Exception {
        when(orderService.getOrder(customerId, 42L)).thenReturn(
                order(42L, OrderStatus.STOCK_RESERVED, PaymentStatus.NONE, null, true));
        when(orderService.getOrder(aliceId, 42L))
                .thenThrow(new OrderService.OrderNotFoundException(42L));

        mockMvc.perform(get("/api/orders/42").session(authenticatedSession(CUSTOMER_LOGIN)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(42));
        mockMvc.perform(get("/api/orders/42").session(authenticatedSession(ALICE_LOGIN)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.code").value("ORDER_NOT_FOUND"));
    }

    @Test
    void cancelOwnOrderSucceedsAndAnotherUsersOrderReturns404() throws Exception {
        when(orderService.cancelOrder(customerId, 42L)).thenReturn(
                order(42L, OrderStatus.CANCELLED, PaymentStatus.NONE,
                        FailureReason.CUSTOMER_CANCELLED, false));
        when(orderService.cancelOrder(aliceId, 42L))
                .thenThrow(new OrderService.OrderNotFoundException(42L));

        mockMvc.perform(cancel(42L, authenticatedSession(CUSTOMER_LOGIN)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"))
                .andExpect(jsonPath("$.failureReason").value("CUSTOMER_CANCELLED"))
                .andExpect(jsonPath("$.cancellable").value(false));
        mockMvc.perform(cancel(42L, authenticatedSession(ALICE_LOGIN)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("ORDER_NOT_FOUND"));
    }

    @Test
    void cancellationNotAllowedReturns409() throws Exception {
        when(orderService.cancelOrder(customerId, 42L))
                .thenThrow(new OrderService.CancellationNotAllowedException(42L, "DELIVERY_REQUESTED"));

        mockMvc.perform(cancel(42L, authenticatedSession(CUSTOMER_LOGIN)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.code").value("CANCELLATION_NOT_ALLOWED"));
    }

    @Test
    void unauthenticatedOrderRequestReturns401() throws Exception {
        mockMvc.perform(get("/api/orders"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));

        verifyNoInteractions(orderService);
    }

    @Test
    void exhaustedPlacementConflictReturns409OnlyFromPostEndpoint() throws Exception {
        when(orderService.placeOrder(customerId, 7L, 2))
                .thenThrow(new ObjectOptimisticLockingFailureException(
                        "Concurrent stock update", new RuntimeException("conflict")));

        mockMvc.perform(post("/api/orders")
                        .session(authenticatedSession(CUSTOMER_LOGIN))
                        .header(REQUESTED_WITH, XML_HTTP_REQUEST)
                        .contentType("application/json")
                        .content("""
                                {"productId":7,"quantity":2}
                                """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.code").value("ORDER_CONFLICT"))
                .andExpect(jsonPath("$.message").value(
                        "Order could not be placed due to concurrent stock updates."));
    }

    private org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder cancel(
            long orderId, MockHttpSession session) {
        return post("/api/orders/{id}/cancel", orderId)
                .session(session)
                .header(REQUESTED_WITH, XML_HTTP_REQUEST)
                .header("Origin", TRUSTED_ORIGIN);
    }

    private MockHttpSession authenticatedSession(String body) throws Exception {
        return (MockHttpSession) mockMvc.perform(post("/api/auth/login")
                        .contentType("application/json")
                        .header(REQUESTED_WITH, XML_HTTP_REQUEST)
                        .header("Origin", TRUSTED_ORIGIN)
                        .content(body))
                .andExpect(status().isOk())
                .andReturn().getRequest().getSession(false);
    }

    private static OrderView order(long id, OrderStatus status, PaymentStatus paymentStatus,
                                   FailureReason failureReason, boolean cancellable) {
        return new OrderView(
                id,
                7L,
                "Wireless Mouse",
                2,
                new BigDecimal("29.90"),
                new BigDecimal("59.80"),
                status,
                paymentStatus,
                failureReason,
                cancellable,
                Instant.parse("2026-10-22T01:00:00Z"),
                Instant.parse("2026-10-22T01:01:00Z"));
    }
}

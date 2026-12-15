package comp5348.store.integration.payment;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.client.ClientHttpRequestFactory;
import org.springframework.mock.http.client.MockClientHttpRequest;
import org.springframework.mock.http.client.MockClientHttpResponse;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.ExpectedCount.times;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class RestPaymentGatewayTest {

    private static final String COMPLETED_BODY = """
            {
              "transactionId": 15,
              "idempotencyKey": "PAYMENT-42",
              "status": "COMPLETED",
              "failureReason": null
            }
            """;

    private MockRestServiceServer server;
    private RestPaymentGateway gateway;

    @AfterEach
    void verifyServer() {
        if (server != null) {
            server.verify();
        }
    }

    private void useMockServer() {
        RestClient.Builder builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        gateway = new RestPaymentGateway(builder.baseUrl("http://bank.test").build());
    }

    private void useRequestFactory(ClientHttpRequestFactory factory) {
        gateway = new RestPaymentGateway(RestClient.builder()
                .baseUrl("http://bank.test")
                .requestFactory(factory)
                .build());
    }

    @Test
    void sendsPaymentAndMapsCompletedResponse() {
        useMockServer();
        server.expect(requestTo("http://bank.test/api/payments"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("Idempotency-Key", "PAYMENT-42"))
                .andExpect(jsonPath("$.orderId").value(42))
                .andExpect(jsonPath("$.fromAccount").value("CUST-001"))
                .andExpect(jsonPath("$.toAccount").value("STORE-001"))
                .andExpect(jsonPath("$.amount").value(25.50))
                .andRespond(withSuccess(COMPLETED_BODY, MediaType.APPLICATION_JSON));

        PaymentResult result = gateway.pay(new PaymentRequest(42, "CUST-001", new BigDecimal("25.50")));

        assertThat(result).isEqualTo(PaymentResult.completed(15));
    }

    @Test
    void sendsRefundInTheOppositeDirectionAndMapsDeclinedResponse() {
        useMockServer();
        server.expect(requestTo("http://bank.test/api/refunds"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("Idempotency-Key", "REFUND-42"))
                .andExpect(jsonPath("$.fromAccount").value("STORE-001"))
                .andExpect(jsonPath("$.toAccount").value("CUST-001"))
                .andRespond(withSuccess("""
                        {
                          "transactionId": 16,
                          "idempotencyKey": "REFUND-42",
                          "status": "FAILED",
                          "failureReason": "ACCOUNT_NOT_FOUND"
                        }
                        """, MediaType.APPLICATION_JSON));

        PaymentResult result = gateway.refund(new PaymentRequest(42, "CUST-001", new BigDecimal("25.50")));

        assertThat(result).isEqualTo(PaymentResult.declined(16L, "ACCOUNT_NOT_FOUND"));
    }

    /**
     * Regression test for the F2 bug: a read timeout raised while Spring reads the response body is
     * wrapped in a plain {@code RestClientException}, not a {@code ResourceAccessException}. The gateway
     * must still retry with the same idempotency key.
     */
    @Test
    void retriesWhenReadingTheResponseBodyTimesOutThenSucceeds() {
        List<MockClientHttpRequest> requests = new ArrayList<>();
        useRequestFactory(bodyTimeoutThenSuccess(1, requests));

        PaymentResult result = gateway.pay(new PaymentRequest(42, "CUST-001", new BigDecimal("25.50")));

        assertThat(result).isEqualTo(PaymentResult.completed(15));
        assertThat(requests).hasSize(2);
        assertThat(requests).allSatisfy(request ->
                assertThat(request.getHeaders().getFirst("Idempotency-Key")).isEqualTo("PAYMENT-42"));
    }

    @Test
    void givesUpAfterThreeResponseBodyTimeouts() {
        List<MockClientHttpRequest> requests = new ArrayList<>();
        useRequestFactory(bodyTimeoutThenSuccess(3, requests));

        PaymentResult result = gateway.pay(new PaymentRequest(42, "CUST-001", new BigDecimal("25.50")));

        assertThat(result.outcome()).isEqualTo(PaymentOutcome.UNAVAILABLE);
        assertThat(result.transactionId()).isNull();
        assertThat(requests).hasSize(3);
        assertThat(requests).allSatisfy(request ->
                assertThat(request.getHeaders().getFirst("Idempotency-Key")).isEqualTo("PAYMENT-42"));
    }

    @Test
    void doesNotRetryWhenTheConnectionIsRefused() {
        useMockServer();
        server.expect(times(1), requestTo("http://bank.test/api/payments"))
                .andExpect(header("Idempotency-Key", "PAYMENT-42"))
                .andRespond(withException(new ConnectException("Connection refused")));

        PaymentResult result = gateway.pay(new PaymentRequest(42, "CUST-001", new BigDecimal("25.50")));

        assertThat(result.outcome()).isEqualTo(PaymentOutcome.UNAVAILABLE);
    }

    @Test
    void doesNotRetryOnHttpError() {
        useMockServer();
        server.expect(times(1), requestTo("http://bank.test/api/payments"))
                .andRespond(withStatus(HttpStatus.BAD_REQUEST).body("bad request"));

        PaymentResult result = gateway.pay(new PaymentRequest(42, "CUST-001", new BigDecimal("25.50")));

        assertThat(result.outcome()).isEqualTo(PaymentOutcome.UNAVAILABLE);
        assertThat(result.failureReason()).contains("400");
    }

    // --- helpers -------------------------------------------------------------------------------

    /** Fails {@code timeouts} response bodies with a read timeout, then answers with a completed payment. */
    private static ClientHttpRequestFactory bodyTimeoutThenSuccess(int timeouts, List<MockClientHttpRequest> requests) {
        AtomicInteger calls = new AtomicInteger();
        return (uri, httpMethod) -> {
            MockClientHttpRequest request = new MockClientHttpRequest(httpMethod, uri);
            requests.add(request);
            if (calls.incrementAndGet() <= timeouts) {
                MockClientHttpResponse response = new MockClientHttpResponse(timedOutBody(), HttpStatus.OK);
                response.getHeaders().setContentType(MediaType.APPLICATION_JSON);
                request.setResponse(response);
            } else {
                MockClientHttpResponse response = new MockClientHttpResponse(
                        COMPLETED_BODY.getBytes(StandardCharsets.UTF_8), HttpStatus.OK);
                response.getHeaders().setContentType(MediaType.APPLICATION_JSON);
                request.setResponse(response);
            }
            return request;
        };
    }

    private static InputStream timedOutBody() {
        return new InputStream() {
            @Override
            public int read() throws IOException {
                throw new SocketTimeoutException("Read timed out");
            }
        };
    }
}

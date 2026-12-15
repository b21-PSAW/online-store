package comp5348.store.integration.payment;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import java.net.SocketTimeoutException;
import java.time.Duration;

/**
 * Store's REST client for the Bank service.
 *
 * The same idempotency key is reused for every retry. This makes a timeout safe
 * when the Bank completed the transfer but the response did not reach Store.
 *
 * <p>A read timeout does not always surface as {@code ResourceAccessException}: when it happens while
 * Spring is reading the status line or the response body, {@code RestClient} wraps the underlying
 * {@link SocketTimeoutException} in a plain {@link RestClientException} ("Error while extracting
 * response..."). Both shapes must therefore be treated as retryable, see {@link #isTimeout(Throwable)}.
 *
 * <p>Only timeouts are retried. A refused connection, an HTTP error status or an unreadable response is
 * reported as {@link PaymentOutcome#UNAVAILABLE} immediately.
 */
@Component
public class RestPaymentGateway implements PaymentGateway {

    private static final Logger log = LoggerFactory.getLogger(RestPaymentGateway.class);
    private static final String STORE_ACCOUNT = "STORE-001";
    private static final int MAX_RETRIES = 2;

    private final RestClient bankClient;
    private final int maxRetries;

    @Autowired
    public RestPaymentGateway(
            RestClient.Builder restClientBuilder,
            @Value("${store.bank.base-url:http://localhost:8081}") String bankBaseUrl,
            @Value("${store.bank.timeout-ms:3000}") long timeoutMs) {
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        Duration timeout = Duration.ofMillis(timeoutMs);
        requestFactory.setConnectTimeout(timeout);
        requestFactory.setReadTimeout(timeout);

        this.bankClient = restClientBuilder
                .baseUrl(bankBaseUrl)
                .requestFactory(requestFactory)
                .build();
        this.maxRetries = MAX_RETRIES;
    }

    RestPaymentGateway(RestClient bankClient) {
        this.bankClient = bankClient;
        this.maxRetries = MAX_RETRIES;
    }

    @Override
    public PaymentResult pay(PaymentRequest request) {
        return transfer(
                request,
                "/api/payments",
                "PAYMENT-" + request.orderId(),
                new BankTransferRequest(
                        request.orderId(),
                        request.customerAccountNumber(),
                        STORE_ACCOUNT,
                        request.amount()));
    }

    @Override
    public PaymentResult refund(PaymentRequest request) {
        return transfer(
                request,
                "/api/refunds",
                "REFUND-" + request.orderId(),
                new BankTransferRequest(
                        request.orderId(),
                        STORE_ACCOUNT,
                        request.customerAccountNumber(),
                        request.amount()));
    }

    private PaymentResult transfer(
            PaymentRequest request,
            String path,
            String idempotencyKey,
            BankTransferRequest body) {
        for (int retry = 0; retry <= maxRetries; retry++) {
            try {
                BankResponse response = bankClient.post()
                        .uri(path)
                        .header("Idempotency-Key", idempotencyKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body(body)
                        .retrieve()
                        .body(BankResponse.class);
                return toPaymentResult(response);
            } catch (RestClientResponseException exception) {
                // The Bank answered with a status code, so it processed the request: retrying cannot help.
                log.warn("Bank returned HTTP {} for order {}",
                        exception.getStatusCode().value(), request.orderId());
                return PaymentResult.unavailable("Bank returned HTTP " + exception.getStatusCode().value());
            } catch (RestClientException exception) {
                if (!isTimeout(exception)) {
                    // Refused connection, DNS failure, broken response, converter problem: not retryable.
                    log.warn("Bank request failed for order {}", request.orderId(), exception);
                    return PaymentResult.unavailable("Bank request failed");
                }
                if (retry == maxRetries) {
                    log.warn("Bank did not answer for order {} after {} retries; payment outcome unknown",
                            request.orderId(), maxRetries);
                    return PaymentResult.unavailable("No response from Bank after " + (maxRetries + 1) + " attempts");
                }
                log.warn("Bank request timed out for order {}; retrying with the same key ({}/{})",
                        request.orderId(), retry + 1, maxRetries);
            }
        }

        return PaymentResult.unavailable("Bank request failed");
    }

    /**
     * True when a {@link SocketTimeoutException} appears anywhere in the cause chain. Spring wraps a
     * timeout raised while reading the status line or the response body in a plain
     * {@link RestClientException}, so the exception type alone is not enough to recognise a timeout.
     */
    private static boolean isTimeout(Throwable failure) {
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            if (cause instanceof SocketTimeoutException) {
                return true;
            }
            if (cause.getCause() == cause) {
                break;
            }
        }
        return false;
    }

    private PaymentResult toPaymentResult(BankResponse response) {
        if (response == null || response.status() == null) {
            return PaymentResult.unavailable("Bank returned an empty response");
        }
        if ("COMPLETED".equals(response.status())) {
            return PaymentResult.completed(response.transactionId());
        }
        if ("FAILED".equals(response.status())) {
            return PaymentResult.declined(response.transactionId(), response.failureReason());
        }
        return PaymentResult.unavailable("Bank returned an unknown status");
    }

    private record BankTransferRequest(
            long orderId,
            String fromAccount,
            String toAccount,
            java.math.BigDecimal amount) {
    }

    private record BankResponse(
            Long transactionId,
            String idempotencyKey,
            String status,
            String failureReason) {
    }
}

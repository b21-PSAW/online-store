package comp5348.bank.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import comp5348.bank.domain.Account;
import comp5348.bank.repository.AccountRepository;
import comp5348.bank.repository.BankTransactionRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class BankControllerTests {

    @Autowired MockMvc mockMvc;
    @Autowired ObjectMapper objectMapper;
    @Autowired AccountRepository accounts;
    @Autowired BankTransactionRepository transactions;

    @BeforeEach
    void resetData() {
        transactions.deleteAllInBatch();
        accounts.deleteAllInBatch();
        accounts.saveAllAndFlush(java.util.List.of(
                new Account("CUST-001", "customer", new BigDecimal("10000.00")),
                new Account("CUST-002", "alice", new BigDecimal("100.00")),
                new Account("STORE-001", "Online Store", BigDecimal.ZERO.setScale(2))));
    }

    @Test
    void completesPaymentAndRefund() throws Exception {
        mockMvc.perform(post("/api/payments")
                        .header("Idempotency-Key", "PAYMENT-HTTP-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(transfer("CUST-001", "STORE-001", "25.00")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COMPLETED"))
                .andExpect(jsonPath("$.failureReason").doesNotExist());

        mockMvc.perform(post("/api/refunds")
                        .header("Idempotency-Key", "REFUND-HTTP-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(transfer("STORE-001", "CUST-001", "25.00")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COMPLETED"));

        assertThat(accounts.findByAccountNumber("CUST-001").orElseThrow().getBalance())
                .isEqualByComparingTo("10000.00");
        assertThat(accounts.findByAccountNumber("STORE-001").orElseThrow().getBalance())
                .isEqualByComparingTo("0.00");
    }

    @Test
    void returnsTheStoredResultForDuplicateIdempotencyKey() throws Exception {
        String firstResponse = mockMvc.perform(post("/api/payments")
                        .header("Idempotency-Key", "PAYMENT-DUPLICATE-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(transfer("CUST-001", "STORE-001", "10.00")))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();

        String secondResponse = mockMvc.perform(post("/api/payments")
                        .header("Idempotency-Key", "PAYMENT-DUPLICATE-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(transfer("CUST-001", "STORE-001", "10.00")))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();

        JsonNode first = objectMapper.readTree(firstResponse);
        JsonNode second = objectMapper.readTree(secondResponse);
        assertThat(second).isEqualTo(first);
        assertThat(transactions.findByIdempotencyKey("PAYMENT-DUPLICATE-1")).isPresent();
        assertThat(accounts.findByAccountNumber("CUST-001").orElseThrow().getBalance())
                .isEqualByComparingTo("9990.00");
    }

    @Test
    void recordsInsufficientFundsWithoutMovingMoney() throws Exception {
        mockMvc.perform(post("/api/payments")
                        .header("Idempotency-Key", "PAYMENT-INSUFFICIENT-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(transfer("CUST-002", "STORE-001", "101.00")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("FAILED"))
                .andExpect(jsonPath("$.failureReason").value("INSUFFICIENT_FUNDS"));

        assertThat(accounts.findByAccountNumber("CUST-002").orElseThrow().getBalance())
                .isEqualByComparingTo("100.00");
        assertThat(accounts.findByAccountNumber("STORE-001").orElseThrow().getBalance())
                .isEqualByComparingTo("0.00");
    }

    @Test
    void recordsUnknownAccount() throws Exception {
        mockMvc.perform(post("/api/payments")
                        .header("Idempotency-Key", "PAYMENT-UNKNOWN-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(transfer("UNKNOWN", "STORE-001", "10.00")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("FAILED"))
                .andExpect(jsonPath("$.failureReason").value("ACCOUNT_NOT_FOUND"));
    }

    @Test
    void rejectsMalformedRequests() throws Exception {
        mockMvc.perform(post("/api/payments")
                        .header("Idempotency-Key", "PAYMENT-INVALID-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(transfer("CUST-001", "STORE-001", "-1.00")))
                .andExpect(status().isBadRequest());

        mockMvc.perform(post("/api/payments")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(transfer("CUST-001", "STORE-001", "1.00")))
                .andExpect(status().isBadRequest());
    }

    private static String transfer(String fromAccount, String toAccount, String amount) {
        return """
                {
                  "orderId": 42,
                  "fromAccount": "%s",
                  "toAccount": "%s",
                  "amount": %s
                }
                """.formatted(fromAccount, toAccount, amount);
    }
}

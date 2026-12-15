package comp5348.bank.service;

import comp5348.bank.domain.Account;
import comp5348.bank.domain.BankTransaction;
import comp5348.bank.domain.TransactionStatus;
import comp5348.bank.domain.TransactionType;
import comp5348.bank.repository.AccountRepository;
import comp5348.bank.repository.BankTransactionRepository;
import comp5348.bank.web.TransactionResponse;
import comp5348.bank.web.TransferRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;

@Service
public class BankService {

    private static final Logger log = LoggerFactory.getLogger(BankService.class);

    private final AccountRepository accounts;
    private final BankTransactionRepository transactions;
    private final long simulatedDelayMs;

    public BankService(AccountRepository accounts,
                       BankTransactionRepository transactions,
                       @Value("${bank.simulated-delay-ms:0}") long simulatedDelayMs) {
        this.accounts = accounts;
        this.transactions = transactions;
        this.simulatedDelayMs = simulatedDelayMs;
    }

    @Transactional
    public synchronized TransactionResponse transfer(String idempotencyKey,
                                                     TransactionType type,
                                                     TransferRequest request) {
        requireIdempotencyKey(idempotencyKey);
        applySimulatedDelay();

        BankTransaction existing = transactions.findByIdempotencyKey(idempotencyKey).orElse(null);
        if (existing != null) {
            log.info("Returning stored result for idempotency key {}", idempotencyKey);
            return TransactionResponse.from(existing);
        }

        MDC.put("orderId", String.valueOf(request.orderId()));
        try {
            Account from = accounts.findByAccountNumber(request.fromAccount()).orElse(null);
            Account to = accounts.findByAccountNumber(request.toAccount()).orElse(null);

            if (from == null || to == null) {
                return saveFailure(idempotencyKey, type, request, "ACCOUNT_NOT_FOUND");
            }

            if (from.getBalance().compareTo(request.amount()) < 0) {
                return saveFailure(idempotencyKey, type, request, "INSUFFICIENT_FUNDS");
            }

            from.debit(request.amount());
            to.credit(request.amount());

            BankTransaction transaction = new BankTransaction(
                    idempotencyKey,
                    type,
                    request.fromAccount(),
                    request.toAccount(),
                    request.amount(),
                    TransactionStatus.COMPLETED,
                    null);
            BankTransaction saved = transactions.saveAndFlush(transaction);
            log.info("Bank transfer completed: {} {} -> {} amount={}",
                    type, request.fromAccount(), request.toAccount(), request.amount());
            return TransactionResponse.from(saved);
        } finally {
            MDC.remove("orderId");
        }
    }

    private TransactionResponse saveFailure(String idempotencyKey,
                                            TransactionType type,
                                            TransferRequest request,
                                            String reason) {
        BankTransaction transaction = new BankTransaction(
                idempotencyKey,
                type,
                request.fromAccount(),
                request.toAccount(),
                request.amount(),
                TransactionStatus.FAILED,
                reason);
        BankTransaction saved = transactions.saveAndFlush(transaction);
        log.info("Bank transfer failed: reason={} type={} from={} to={} amount={}",
                reason, type, request.fromAccount(), request.toAccount(), request.amount());
        return TransactionResponse.from(saved);
    }

    private void requireIdempotencyKey(String idempotencyKey) {
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            throw new IllegalArgumentException("Idempotency-Key is required");
        }
    }

    private void applySimulatedDelay() {
        if (simulatedDelayMs <= 0) {
            return;
        }
        try {
            Thread.sleep(simulatedDelayMs);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Bank delay was interrupted", exception);
        }
    }
}

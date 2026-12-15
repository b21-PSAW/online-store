package comp5348.bank.web;

import comp5348.bank.domain.TransactionType;
import comp5348.bank.service.BankService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api")
public class BankController {

    private static final String IDEMPOTENCY_KEY_HEADER = "Idempotency-Key";

    private final BankService bankService;

    public BankController(BankService bankService) {
        this.bankService = bankService;
    }

    @PostMapping("/payments")
    @ResponseStatus(HttpStatus.OK)
    public TransactionResponse payment(
            @RequestHeader(IDEMPOTENCY_KEY_HEADER) String idempotencyKey,
            @Valid @RequestBody TransferRequest request) {
        return bankService.transfer(idempotencyKey, TransactionType.PAYMENT, request);
    }

    @PostMapping("/refunds")
    @ResponseStatus(HttpStatus.OK)
    public TransactionResponse refund(
            @RequestHeader(IDEMPOTENCY_KEY_HEADER) String idempotencyKey,
            @Valid @RequestBody TransferRequest request) {
        return bankService.transfer(idempotencyKey, TransactionType.REFUND, request);
    }
}

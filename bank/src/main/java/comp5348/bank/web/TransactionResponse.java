package comp5348.bank.web;

import comp5348.bank.domain.BankTransaction;
import comp5348.bank.domain.TransactionStatus;

public record TransactionResponse(
        Long transactionId,
        String idempotencyKey,
        TransactionStatus status,
        String failureReason) {

    public static TransactionResponse from(BankTransaction transaction) {
        return new TransactionResponse(
                transaction.getId(),
                transaction.getIdempotencyKey(),
                transaction.getStatus(),
                transaction.getFailureReason());
    }
}

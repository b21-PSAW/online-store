package comp5348.bank.repository;

import comp5348.bank.domain.BankTransaction;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface BankTransactionRepository extends JpaRepository<BankTransaction, Long> {
    Optional<BankTransaction> findByIdempotencyKey(String idempotencyKey);
}

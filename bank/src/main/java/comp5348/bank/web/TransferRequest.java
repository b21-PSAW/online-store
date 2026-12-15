package comp5348.bank.web;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;

public record TransferRequest(
        @NotNull @Positive Long orderId,
        @NotBlank @Size(max = 30) String fromAccount,
        @NotBlank @Size(max = 30) String toAccount,
        @NotNull @Positive BigDecimal amount) {
}

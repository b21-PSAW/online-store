package comp5348.store.web.order;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

public record PlaceOrderRequest(
        @NotNull @Positive Long productId,
        @NotNull @Min(1) Integer quantity) {
}

package comp5348.store.web.product;

import comp5348.store.domain.Product;

import java.math.BigDecimal;

public record ProductView(
        long id,
        String name,
        String description,
        BigDecimal price) {

    static ProductView from(Product product) {
        return new ProductView(
                product.getId(),
                product.getName(),
                product.getDescription(),
                product.getPrice());
    }
}

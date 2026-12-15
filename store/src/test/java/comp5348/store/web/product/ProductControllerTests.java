package comp5348.store.web.product;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class ProductControllerTests {

    private static final Set<String> PRODUCT_FIELDS = Set.of("id", "name", "description", "price");

    @Autowired MockMvc mockMvc;
    @Autowired ObjectMapper objectMapper;

    @Test
    void productListIsPublicAndReturnsRawArray() throws Exception {
        mockMvc.perform(get("/api/products"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$").isArray());
    }

    @Test
    void returnsSeededProductsWithOnlyApprovedFields() throws Exception {
        JsonNode products = responseJson();

        assertThat(products).hasSize(3);
        assertThat(products).extracting(product -> product.get("name").asText())
                .containsExactly("Mechanical Keyboard", "Wireless Mouse", "27-inch Monitor");
        products.forEach(product -> {
            Set<String> fields = new HashSet<>();
            product.fieldNames().forEachRemaining(fields::add);
            assertThat(fields).isEqualTo(PRODUCT_FIELDS);
        });
    }

    @Test
    void serializesPricesAsJsonNumbers() throws Exception {
        JsonNode products = responseJson();

        products.forEach(product -> assertThat(product.get("price").isNumber()).isTrue());
    }

    @Test
    void sortsProductsByIdAscending() throws Exception {
        JsonNode products = responseJson();
        List<Long> ids = new ArrayList<>();
        products.forEach(product -> ids.add(product.get("id").asLong()));

        assertThat(ids).isSorted();
    }

    private JsonNode responseJson() throws Exception {
        MvcResult result = mockMvc.perform(get("/api/products"))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsByteArray());
    }
}

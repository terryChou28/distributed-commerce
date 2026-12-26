package com.amigoscode.commerce;

import com.amigoscode.commerce.model.CommerceModels.Product;
import com.amigoscode.commerce.repository.ProductRepository;
import com.amigoscode.commerce.service.CatalogService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.web.server.ResponseStatusException;

import java.time.Duration;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class CommerceCatalogTest {
    private static final String CACHE_KEY = "commerce:catalog:v1";
    private static final List<Product> CATALOG = List.of(new Product(1, "Notebook", "A notebook", 500));
    private ProductRepository products;
    private StringRedisTemplate redis;
    private ValueOperations<String, String> values;
    private ObjectMapper json;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setup() {
        products = mock(ProductRepository.class);
        redis = mock(StringRedisTemplate.class);
        values = mock(ValueOperations.class);
        json = new ObjectMapper();
        when(redis.opsForValue()).thenReturn(values);
    }

    @Test
    void usesCachedMetadataWithoutQueryingDatabase() throws Exception {
        when(values.get(CACHE_KEY)).thenReturn(json.writeValueAsString(CATALOG));
        var service = new CatalogService(products, redis, json, true);

        assertEquals(CATALOG, service.list());
        verifyNoInteractions(products);
    }

    @Test
    void cachesDatabaseResultOnMiss() throws Exception {
        when(products.findAll()).thenReturn(CATALOG);
        var service = new CatalogService(products, redis, json, true);

        assertEquals(CATALOG, service.list());
        verify(values).set(CACHE_KEY, json.writeValueAsString(CATALOG), Duration.ofSeconds(60));
    }

    @Test
    void fallsBackToDatabaseWhenRedisUnavailableAndReadsLiveStock() {
        when(redis.opsForValue()).thenThrow(new RedisConnectionFailureException("Test Redis unavailable"));
        when(products.findAll()).thenReturn(CATALOG);
        when(products.findStock(1)).thenReturn(Optional.of(3));
        var service = new CatalogService(products, redis, json, true);

        assertEquals(CATALOG, service.list());
        assertEquals(3, service.stock(1));
        assertEquals(404, assertThrows(ResponseStatusException.class, () -> service.stock(99))
                .getStatusCode().value());
    }
}

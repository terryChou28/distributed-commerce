package com.amigoscode.commerce;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.time.Duration;
import java.util.List;
import static com.amigoscode.commerce.CommerceModels.Product;

@Service
public class CatalogService {
    private final JdbcTemplate db;
    private final StringRedisTemplate redis;
    private final ObjectMapper json;
    private final boolean cacheEnabled;
    private static final String KEY = "commerce:catalog:v1";

    public CatalogService(JdbcTemplate db, StringRedisTemplate redis, ObjectMapper json,
                          @Value("${commerce.cache.enabled:false}") boolean cacheEnabled) {
        this.db = db; this.redis = redis; this.json = json; this.cacheEnabled = cacheEnabled;
    }

    public List<Product> list() {
        if (cacheEnabled) try {
            String value = redis.opsForValue().get(KEY);
            if (value != null) return json.readValue(value, new TypeReference<List<Product>>() {});
        } catch (Exception ignored) { /* Redis is an optimization, not the source of truth. */ }
        var products = db.query("SELECT id, name, description, price_cents FROM commerce_product ORDER BY id",
                (r, n) -> new Product(r.getLong(1), r.getString(2), r.getString(3), r.getLong(4)));
        if (cacheEnabled) try {
            redis.opsForValue().set(KEY, json.writeValueAsString(products), Duration.ofSeconds(60));
        } catch (Exception ignored) { /* Continue with database result. */ }
        return products;
    }

    public int stock(long id) {
        return db.query("SELECT stock FROM commerce_product WHERE id = ?", (r,n) -> r.getInt(1), id)
                .stream().findFirst().orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Product not found"));
    }
}

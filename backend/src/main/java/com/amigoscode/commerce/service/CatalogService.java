package com.amigoscode.commerce.service;

import com.amigoscode.commerce.model.CommerceModels.Product;
import com.amigoscode.commerce.repository.ProductRepository;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.time.Duration;
import java.util.List;

@Service
public class CatalogService {
    private static final String KEY = "commerce:catalog:v1";
    private final ProductRepository products;
    private final StringRedisTemplate redis;
    private final ObjectMapper json;
    private final boolean cacheEnabled;

    public CatalogService(ProductRepository products, StringRedisTemplate redis, ObjectMapper json,
                          @Value("${commerce.cache.enabled:false}") boolean cacheEnabled) {
        this.products = products;
        this.redis = redis;
        this.json = json;
        this.cacheEnabled = cacheEnabled;
    }

    public List<Product> list() {
        if (cacheEnabled) {
            try {
                String value = redis.opsForValue().get(KEY);
                if (value != null) {
                    return json.readValue(value, new TypeReference<List<Product>>() {});
                }
            } catch (Exception ignored) {
                // Redis is an optimization, not the source of truth.
            }
        }
        var catalog = products.findAll();
        if (cacheEnabled) {
            try {
                redis.opsForValue().set(KEY, json.writeValueAsString(catalog), Duration.ofSeconds(60));
            } catch (Exception ignored) {
                // Continue with the database result.
            }
        }
        return catalog;
    }

    public int stock(long id) {
        return products.findStock(id).orElseThrow(() ->
                new ResponseStatusException(HttpStatus.NOT_FOUND, "Product not found"));
    }
}

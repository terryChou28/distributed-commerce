package com.amigoscode.commerce.controller;

import com.amigoscode.commerce.model.CommerceModels.Order;
import com.amigoscode.commerce.model.CommerceModels.OrderRequest;
import com.amigoscode.commerce.model.CommerceModels.Product;
import com.amigoscode.commerce.service.CatalogService;
import com.amigoscode.commerce.service.OrderService;
import com.amigoscode.customer.Customer;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1")
public class CommerceController {
    private final CatalogService catalog;
    private final OrderService orders;

    public CommerceController(CatalogService catalog, OrderService orders) {
        this.catalog = catalog;
        this.orders = orders;
    }

    @GetMapping("/products")
    public List<Product> products() {
        return catalog.list();
    }

    @GetMapping("/products/{id}/stock")
    public Map<String, Integer> stock(@PathVariable("id") long id) {
        return Map.of("stock", catalog.stock(id));
    }

    @PostMapping("/orders")
    public ResponseEntity<Order> checkout(@AuthenticationPrincipal Customer customer,
            @RequestHeader("Idempotency-Key") String key, @RequestBody OrderRequest request) {
        var result = orders.checkout(customer.getId(), key, request);
        return ResponseEntity.status(result.created() ? HttpStatus.CREATED : HttpStatus.OK).body(result.order());
    }

    @GetMapping("/orders")
    public List<Order> orders(@AuthenticationPrincipal Customer customer) {
        return orders.list(customer.getId());
    }

    @GetMapping("/orders/{id}")
    public Order order(@AuthenticationPrincipal Customer customer, @PathVariable("id") String id) {
        return orders.get(customer.getId(), id);
    }
}

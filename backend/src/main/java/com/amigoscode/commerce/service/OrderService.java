package com.amigoscode.commerce.service;

import com.amigoscode.commerce.model.CommerceModels.Checkout;
import com.amigoscode.commerce.model.CommerceModels.Order;
import com.amigoscode.commerce.model.CommerceModels.OrderItem;
import com.amigoscode.commerce.model.CommerceModels.OrderRequest;
import com.amigoscode.commerce.repository.OrderRepository;
import com.amigoscode.commerce.repository.OutboxRepository;
import com.amigoscode.commerce.repository.ProductRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
public class OrderService {
    private final OrderRepository orders;
    private final ProductRepository products;
    private final OutboxRepository outbox;

    public OrderService(OrderRepository orders, ProductRepository products, OutboxRepository outbox) {
        this.orders = orders;
        this.products = products;
        this.outbox = outbox;
    }

    @Transactional
    public Checkout checkout(long customerId, String key, OrderRequest request) {
        if (key == null || !key.matches("[A-Za-z0-9._:-]{1,128}")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A valid Idempotency-Key is required");
        }
        var quantities = normalize(request);
        var fingerprint = fingerprint(quantities);

        // Serialize requests for this customer, not the whole system. This also
        // handles concurrent requests with the same key before any order exists.
        if (!orders.lockCustomer(customerId)) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        }
        var previous = orders.findByRequestKey(customerId, key);
        if (previous.isPresent()) {
            var existing = previous.get();
            if (!fingerprint.equals(existing.fingerprint())) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Idempotency key already used for another basket");
            }
            return new Checkout(get(customerId, existing.id()), false);
        }

        String id = UUID.randomUUID().toString();
        var items = new ArrayList<OrderItem>();
        long total = 0;
        // TreeMap ensures all checkouts acquire inventory locks in the same order.
        for (var line : quantities.entrySet()) {
            long productId = line.getKey();
            int quantity = line.getValue();
            var product = products.lockStock(productId).orElseThrow(() ->
                    new ResponseStatusException(HttpStatus.NOT_FOUND, "Product not found: " + productId));
            if (product.stock() < quantity || !products.reserveStock(productId, quantity)) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Insufficient stock for " + product.name());
            }
            items.add(new OrderItem(productId, product.name(), quantity, product.priceCents()));
            total = Math.addExact(total, Math.multiplyExact(product.priceCents(), (long) quantity));
        }
        var order = new Order(id, total, "PENDING", items);
        // All repositories share this transaction, so stock, order and outbox commit together.
        orders.insert(customerId, key, fingerprint, order);
        outbox.insert(id);
        return new Checkout(order, true);
    }

    @Transactional(readOnly = true)
    public Order get(long customerId, String id) {
        return orders.findById(customerId, id).orElseThrow(() ->
                new ResponseStatusException(HttpStatus.NOT_FOUND, "Order not found"));
    }

    @Transactional(readOnly = true)
    public List<Order> list(long customerId) {
        return orders.findRecentIds(customerId).stream().map(id -> get(customerId, id)).toList();
    }

    @Transactional
    public void fulfill(String id) {
        // A repeated delivery cannot cause a second state transition.
        if (!orders.markProcessed(id) && !orders.exists(id)) {
            throw new IllegalArgumentException("Unknown order");
        }
    }

    private static SortedMap<Long, Integer> normalize(OrderRequest request) {
        if (request == null || request.items() == null || request.items().isEmpty() || request.items().size() > 50) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Expected 1–50 order lines");
        }
        var result = new TreeMap<Long, Integer>();
        for (var item : request.items()) {
            if (item == null || item.productId() == null || item.productId() <= 0 ||
                    item.quantity() == null || item.quantity() < 1 || item.quantity() > 100) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid product or quantity");
            }
            int quantity = result.merge(item.productId(), item.quantity(), Integer::sum);
            if (quantity > 100) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Maximum 100 units per product");
            }
        }
        return result;
    }

    private static String fingerprint(SortedMap<Long, Integer> items) {
        String canonical = items.entrySet().stream().map(e -> e.getKey() + ":" + e.getValue())
                .collect(Collectors.joining(","));
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(canonical.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}

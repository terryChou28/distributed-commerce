package com.amigoscode.commerce;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.*;
import java.util.stream.Collectors;

import static com.amigoscode.commerce.CommerceModels.*;

@Service
public class OrderService {
    private final JdbcTemplate db;

    public OrderService(JdbcTemplate db) { this.db = db; }

    @Transactional
    public Checkout checkout(long customerId, String key, OrderRequest request) {
        if (key == null || !key.matches("[A-Za-z0-9._:-]{1,128}"))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A valid Idempotency-Key is required");
        var quantities = normalize(request);
        var fingerprint = fingerprint(quantities);

        // Serialize requests for this customer, not the whole system. This also
        // handles concurrent requests with the same key before any order exists.
        if (db.query("SELECT id FROM customer WHERE id = ? FOR UPDATE",
                (rs, n) -> rs.getLong(1), customerId).isEmpty())
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        var previous = db.query("""
                SELECT id, request_fingerprint FROM commerce_order
                WHERE customer_id = ? AND request_key = ?
                """, (rs, n) -> new String[]{rs.getString(1), rs.getString(2)}, customerId, key);
        if (!previous.isEmpty()) {
            if (!fingerprint.equals(previous.get(0)[1]))
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Idempotency key already used for another basket");
            return new Checkout(get(customerId, previous.get(0)[0]), false);
        }

        String id = UUID.randomUUID().toString();
        var items = new ArrayList<OrderItem>();
        long total = 0;
        // TreeMap ensures all checkouts acquire inventory locks in the same order.
        for (var line : quantities.entrySet()) {
            long productId = line.getKey();
            int quantity = line.getValue();
            var products = db.query("""
                    SELECT name, price_cents, stock FROM commerce_product WHERE id = ? FOR UPDATE
                    """, (rs, n) -> new StockRow(rs.getString(1), rs.getLong(2), rs.getInt(3)), productId);
            if (products.isEmpty())
                throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Product not found: " + productId);
            var product = products.get(0);
            if (product.stock() < quantity || db.update("""
                    UPDATE commerce_product SET stock = stock - ? WHERE id = ? AND stock >= ?
                    """, quantity, productId, quantity) != 1)
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Insufficient stock for " + product.name());
            items.add(new OrderItem(productId, product.name(), quantity, product.price()));
            total = Math.addExact(total, Math.multiplyExact(product.price(), (long) quantity));
        }
        db.update("""
                INSERT INTO commerce_order(id, customer_id, request_key, request_fingerprint, total_cents, status)
                VALUES (?, ?, ?, ?, ?, 'PENDING')
                """, id, customerId, key, fingerprint, total);
        for (var item : items)
            db.update("""
                    INSERT INTO commerce_order_item(order_id, product_id, product_name, quantity, price_cents)
                    VALUES (?, ?, ?, ?, ?)
                    """, id, item.productId(), item.productName(), item.quantity(), item.priceCents());
        // Commit both stock/order and the durable event, or roll all of them back.
        db.update("INSERT INTO commerce_outbox(order_id) VALUES (?)", id);
        return new Checkout(new Order(id, total, "PENDING", items), true);
    }

    @Transactional(readOnly = true)
    public Order get(long customerId, String id) {
        var orders = db.query("""
                SELECT id, total_cents, status FROM commerce_order WHERE id = ? AND customer_id = ?
                """, (rs, n) -> new Order(rs.getString(1), rs.getLong(2), rs.getString(3), List.of()), id, customerId);
        if (orders.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Order not found");
        var order = orders.get(0);
        var items = db.query("""
                SELECT product_id, product_name, quantity, price_cents FROM commerce_order_item
                WHERE order_id = ? ORDER BY product_id
                """, (rs, n) -> new OrderItem(rs.getLong(1), rs.getString(2), rs.getInt(3), rs.getLong(4)), id);
        return new Order(id, order.totalCents(), order.status(), items);
    }

    @Transactional(readOnly = true)
    public List<Order> list(long customerId) {
        return db.query("SELECT id FROM commerce_order WHERE customer_id = ? ORDER BY created_at DESC LIMIT 50",
                (rs, n) -> rs.getString(1), customerId).stream().map(id -> get(customerId, id)).toList();
    }

    // A repeated delivery cannot cause a second state transition.
    @Transactional
    public void fulfill(String id) {
        int changed = db.update("UPDATE commerce_order SET status = 'PROCESSED' WHERE id = ? AND status = 'PENDING'", id);
        if (changed == 0 && db.queryForObject("SELECT COUNT(*) FROM commerce_order WHERE id = ?", Long.class, id) == 0)
            throw new IllegalArgumentException("Unknown order");
    }

    private static SortedMap<Long, Integer> normalize(OrderRequest request) {
        if (request == null || request.items() == null || request.items().isEmpty() || request.items().size() > 50)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Expected 1–50 order lines");
        var result = new TreeMap<Long, Integer>();
        for (var item : request.items()) {
            if (item == null || item.productId() == null || item.productId() <= 0 ||
                    item.quantity() == null || item.quantity() < 1 || item.quantity() > 100)
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid product or quantity");
            int quantity = result.merge(item.productId(), item.quantity(), Integer::sum);
            if (quantity > 100) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Maximum 100 units per product");
        }
        return result;
    }

    private static String fingerprint(SortedMap<Long, Integer> items) {
        String canonical = items.entrySet().stream().map(e -> e.getKey() + ":" + e.getValue())
                .collect(Collectors.joining(","));
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(canonical.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }

    private record StockRow(String name, long price, int stock) {}
}

package com.amigoscode.commerce.repository;

import com.amigoscode.commerce.model.CommerceModels.Order;
import com.amigoscode.commerce.model.CommerceModels.OrderItem;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public class OrderRepository {
    private final JdbcTemplate db;

    public OrderRepository(JdbcTemplate db) {
        this.db = db;
    }

    public boolean lockCustomer(long customerId) {
        return !db.query("SELECT id FROM customer WHERE id = ? FOR UPDATE",
                (row, index) -> row.getLong(1), customerId).isEmpty();
    }

    public Optional<ExistingOrder> findByRequestKey(long customerId, String key) {
        return db.query("""
                SELECT id, request_fingerprint FROM commerce_order
                WHERE customer_id = ? AND request_key = ?
                """, (row, index) -> new ExistingOrder(row.getString(1), row.getString(2)), customerId, key)
                .stream().findFirst();
    }

    public void insert(long customerId, String key, String fingerprint, Order order) {
        db.update("""
                INSERT INTO commerce_order(id, customer_id, request_key, request_fingerprint, total_cents, status)
                VALUES (?, ?, ?, ?, ?, 'PENDING')
                """, order.id(), customerId, key, fingerprint, order.totalCents());
        for (OrderItem item : order.items()) {
            db.update("""
                    INSERT INTO commerce_order_item(order_id, product_id, product_name, quantity, price_cents)
                    VALUES (?, ?, ?, ?, ?)
                    """, order.id(), item.productId(), item.productName(), item.quantity(), item.priceCents());
        }
    }

    public Optional<Order> findById(long customerId, String orderId) {
        var rows = db.query("""
                SELECT id, total_cents, status FROM commerce_order WHERE id = ? AND customer_id = ?
                """, (row, index) -> new Order(row.getString(1), row.getLong(2), row.getString(3), List.of()),
                orderId, customerId);
        if (rows.isEmpty()) {
            return Optional.empty();
        }
        Order order = rows.get(0);
        var items = db.query("""
                SELECT product_id, product_name, quantity, price_cents FROM commerce_order_item
                WHERE order_id = ? ORDER BY product_id
                """, (row, index) -> new OrderItem(row.getLong(1), row.getString(2), row.getInt(3), row.getLong(4)),
                orderId);
        return Optional.of(new Order(order.id(), order.totalCents(), order.status(), items));
    }

    public List<String> findRecentIds(long customerId) {
        return db.query("SELECT id FROM commerce_order WHERE customer_id = ? ORDER BY created_at DESC LIMIT 50",
                (row, index) -> row.getString(1), customerId);
    }

    public boolean markProcessed(String orderId) {
        return db.update("UPDATE commerce_order SET status = 'PROCESSED' WHERE id = ? AND status = 'PENDING'",
                orderId) == 1;
    }

    public boolean exists(String orderId) {
        return db.queryForObject("SELECT COUNT(*) FROM commerce_order WHERE id = ?", Long.class, orderId) > 0;
    }

    public record ExistingOrder(String id, String fingerprint) {}
}

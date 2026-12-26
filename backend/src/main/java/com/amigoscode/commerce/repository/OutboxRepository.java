package com.amigoscode.commerce.repository;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public class OutboxRepository {
    private final JdbcTemplate db;

    public OutboxRepository(JdbcTemplate db) {
        this.db = db;
    }

    public void insert(String orderId) {
        db.update("INSERT INTO commerce_outbox(order_id) VALUES (?)", orderId);
    }

    public List<String> findUnpublishedOrderIds() {
        return db.query("""
                SELECT order_id FROM commerce_outbox WHERE published_at IS NULL ORDER BY created_at LIMIT 50
                """, (row, index) -> row.getString(1));
    }

    public void markPublished(String orderId) {
        db.update("UPDATE commerce_outbox SET published_at = CURRENT_TIMESTAMP WHERE order_id = ?", orderId);
    }
}

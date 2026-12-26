package com.amigoscode.commerce.repository;

import com.amigoscode.commerce.model.CommerceModels.Product;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public class ProductRepository {
    private final JdbcTemplate db;

    public ProductRepository(JdbcTemplate db) {
        this.db = db;
    }

    public List<Product> findAll() {
        return db.query("SELECT id, name, description, price_cents FROM commerce_product ORDER BY id",
                (row, index) -> new Product(row.getLong(1), row.getString(2), row.getString(3), row.getLong(4)));
    }

    // Read the current database, not a potentially stale cached price or stock.
    // This bounded catalog is sufficient for the demonstration's lexical retrieval.
    public List<Product> findAvailable() {
        return db.query("SELECT id, name, description, price_cents FROM commerce_product WHERE stock > 0 ORDER BY id LIMIT 100",
                (row, index) -> new Product(row.getLong(1), row.getString(2), row.getString(3), row.getLong(4)));
    }

    public Optional<Integer> findStock(long productId) {
        return db.query("SELECT stock FROM commerce_product WHERE id = ?",
                (row, index) -> row.getInt(1), productId).stream().findFirst();
    }

    // Called inside the checkout transaction. The lock is held until it commits or rolls back.
    public Optional<StockRow> lockStock(long productId) {
        return db.query("""
                SELECT name, price_cents, stock FROM commerce_product WHERE id = ? FOR UPDATE
                """, (row, index) -> new StockRow(row.getString(1), row.getLong(2), row.getInt(3)), productId)
                .stream().findFirst();
    }

    public boolean reserveStock(long productId, int quantity) {
        return db.update("""
                UPDATE commerce_product SET stock = stock - ? WHERE id = ? AND stock >= ?
                """, quantity, productId, quantity) == 1;
    }

    public record StockRow(String name, long priceCents, int stock) {}
}

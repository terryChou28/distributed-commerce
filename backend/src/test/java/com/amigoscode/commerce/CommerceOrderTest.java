package com.amigoscode.commerce;

import com.amigoscode.commerce.repository.OrderRepository;
import com.amigoscode.commerce.repository.OutboxRepository;
import com.amigoscode.commerce.repository.ProductRepository;
import com.amigoscode.commerce.service.OrderService;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.*;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.web.server.ResponseStatusException;

import javax.sql.DataSource;
import java.util.List;
import java.util.ArrayList;
import java.util.UUID;
import java.util.concurrent.*;
import java.util.stream.IntStream;
import static org.junit.jupiter.api.Assertions.*;
import static com.amigoscode.commerce.model.CommerceModels.*;

@SpringJUnitConfig(CommerceOrderTest.Config.class)
class CommerceOrderTest {
    @Configuration
    @EnableTransactionManagement
    static class Config {
        @Bean DataSource dataSource() {
            // Optional real, disposable PostgreSQL test database for CI/local validation.
            String url = System.getenv("COMMERCE_TEST_DB_URL");
            if (url == null || url.isBlank()) url = "jdbc:h2:mem:" + UUID.randomUUID() + ";MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=20000";
            var db = new DriverManagerDataSource(url,
                    System.getenv().getOrDefault("COMMERCE_TEST_DB_USER", "sa"),
                    System.getenv().getOrDefault("COMMERCE_TEST_DB_PASSWORD", ""));
            new ResourceDatabasePopulator(
                    new ClassPathResource("db/migration/V1__Initial_Setup.sql"),
                    new ClassPathResource("db/migration/V2__Commerce.sql")).execute(db);
            return db;
        }
        @Bean JdbcTemplate jdbc(DataSource ds) { return new JdbcTemplate(ds); }
        @Bean DataSourceTransactionManager transactionManager(DataSource ds) { return new DataSourceTransactionManager(ds); }
        @Bean OrderRepository orderRepository(JdbcTemplate jdbc) { return new OrderRepository(jdbc); }
        @Bean ProductRepository productRepository(JdbcTemplate jdbc) { return new ProductRepository(jdbc); }
        @Bean OutboxRepository outboxRepository(JdbcTemplate jdbc) { return new OutboxRepository(jdbc); }
        @Bean OrderService orders(OrderRepository orders, ProductRepository products, OutboxRepository outbox) {
            return new OrderService(orders, products, outbox);
        }
    }

    @Autowired JdbcTemplate db;
    @Autowired OrderService orders;
    @Autowired OutboxRepository outbox;
    long productA, productB;

    @BeforeEach
    void reset() {
        db.update("DELETE FROM commerce_outbox");
        db.update("DELETE FROM commerce_order_item");
        db.update("DELETE FROM commerce_order");
        db.update("DELETE FROM customer");
        for (int i = 1; i <= 40; i++) db.update("""
                INSERT INTO customer(id,name,email,password,gender,age) VALUES (?,? ,?,'unused','MALE',25)
                """, i, "Test", "test"+i+"@example.invalid");
        var ids = db.query("SELECT id FROM commerce_product ORDER BY id", (r,n) -> r.getLong(1));
        productA = ids.get(0); productB = ids.get(1);
        db.update("UPDATE commerce_product SET stock = 5 WHERE id = ?", productA);
        db.update("UPDATE commerce_product SET stock = 0 WHERE id = ?", productB);
    }

    OrderRequest basket(long product, int quantity) {
        return new OrderRequest(List.of(new ItemRequest(product, quantity)));
    }

    long count(String table) { return db.queryForObject("SELECT COUNT(*) FROM " + table, Long.class); }
    int stock(long product) { return db.queryForObject("SELECT stock FROM commerce_product WHERE id = ?", Integer.class, product); }

    @Test void competingCustomersCannotOversell() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(12);
        try {
            var tasks = new ArrayList<Callable<Boolean>>();
            for (int i = 1; i <= 40; i++) {
                int customer = i;
                tasks.add(() -> {
                    try { orders.checkout(customer, "same-key", basket(productA, 1)); return true; }
                    catch (ResponseStatusException ex) {
                        assertEquals(409, ex.getStatusCode().value());
                        return false;
                    }
                });
            }
            long accepted = 0;
            for (var future : pool.invokeAll(tasks, 40, TimeUnit.SECONDS)) if(future.get()) accepted++;
            assertEquals(5, accepted);
            assertEquals(0, stock(productA));
            assertEquals(5, count("commerce_order"));
            assertEquals(5, count("commerce_outbox"));
        } finally { pool.shutdownNow(); }
    }

    @Test void simultaneousRetriesCreateOnlyOneOrder() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(8);
        try {
            List<Callable<Checkout>> tasks = IntStream.range(0, 16).mapToObj(i ->
                    (Callable<Checkout>) () -> orders.checkout(1, "retry", basket(productA, 1))).toList();
            var results = pool.invokeAll(tasks, 40, TimeUnit.SECONDS);
            var first = results.get(0).get().order().id();
            for (var f : results) assertEquals(first, f.get().order().id());
            assertEquals(1, count("commerce_order"));
            assertEquals(1, count("commerce_outbox"));
            assertEquals(4, stock(productA));
        } finally { pool.shutdownNow(); }
    }

    @Test void reusedKeyWithDifferentBasketIsRejected() {
        orders.checkout(1, "same", basket(productA, 1));
        assertEquals(409, assertThrows(ResponseStatusException.class,
                () -> orders.checkout(1, "same", basket(productA, 2))).getStatusCode().value());
        assertEquals(4, stock(productA));
    }

    @Test void failedBasketRollsBackAllReservations() {
        assertThrows(ResponseStatusException.class, () -> orders.checkout(1, "basket",
                new OrderRequest(List.of(new ItemRequest(productA, 1), new ItemRequest(productB, 1)))));
        assertEquals(5, stock(productA));
        assertEquals(0, count("commerce_order"));
        assertEquals(0, count("commerce_outbox"));
    }

    @Test void ordersAreScopedToTheirOwner() {
        var order = orders.checkout(1, "test", basket(productA, 1)).order();
        assertEquals(404, assertThrows(ResponseStatusException.class,
                () -> orders.get(2, order.id())).getStatusCode().value());
        assertTrue(orders.list(2).isEmpty());
    }

    @Test void duplicateQueueDeliveryDoesNotApplyTwice() {
        var order = orders.checkout(1, "test", basket(productA, 1)).order();
        orders.fulfill(order.id());
        orders.fulfill(order.id());
        assertEquals("PROCESSED", orders.get(1, order.id()).status());
        assertEquals(4, stock(productA));
        assertEquals(1, count("commerce_order"));
    }

    @Test void publishedOutboxEventsAreNotSelectedAgain() {
        var order = orders.checkout(1, "outbox", basket(productA, 1)).order();
        assertEquals(List.of(order.id()), outbox.findUnpublishedOrderIds());
        outbox.markPublished(order.id());
        assertTrue(outbox.findUnpublishedOrderIds().isEmpty());
        assertEquals(1, count("commerce_outbox"));
    }

    @Test void duplicateLineItemsAreNormalizedAndInvalidInputRejected() {
        var first = orders.checkout(1, "key", new OrderRequest(List.of(
                new ItemRequest(productA, 1), new ItemRequest(productA, 2))));
        var repeat = orders.checkout(1, "key", basket(productA, 3));
        assertEquals(first.order().id(), repeat.order().id());
        assertFalse(repeat.created());
        assertEquals(2, stock(productA));
        assertEquals(400, assertThrows(ResponseStatusException.class,
                () -> orders.checkout(1, "bad", basket(productA, 0))).getStatusCode().value());
    }
}

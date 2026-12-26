package com.amigoscode.commerce.model;

import java.util.List;

public final class CommerceModels {
    private CommerceModels() {}
    public record Product(long id, String name, String description, long priceCents) {}
    public record ItemRequest(Long productId, Integer quantity) {}
    public record OrderRequest(List<ItemRequest> items) {}
    public record OrderItem(long productId, String productName, int quantity, long priceCents) {}
    public record Order(String id, long totalCents, String status, List<OrderItem> items) {}
    public record Checkout(Order order, boolean created) {}
}

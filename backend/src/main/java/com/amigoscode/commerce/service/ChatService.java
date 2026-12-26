package com.amigoscode.commerce.service;

import com.amigoscode.commerce.ai.OllamaClient;
import com.amigoscode.commerce.model.CommerceModels.Product;
import com.amigoscode.commerce.repository.ProductRepository;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.util.*;
import java.util.concurrent.Semaphore;
import java.util.regex.Pattern;

@Service
public class ChatService {
    private static final Pattern BUDGET = Pattern.compile(
            "(?i)(?:under|below|up to|less than|at most|budget(?: of)?)[\\s:$]*([0-9]{1,6}(?:\\.[0-9]{1,2})?)");
    private static final Pattern DOLLAR_BUDGET = Pattern.compile("(?i)\\$([0-9]{1,6}(?:\\.[0-9]{1,2})?)\\s+budget");
    private static final Set<String> STOP_WORDS = Set.of("a", "an", "the", "for", "of", "to", "and", "or",
            "i", "me", "my", "can", "you", "please", "recommend", "show", "find", "want", "need",
            "under", "below", "up", "less", "than", "at", "most", "budget", "cad", "dollars", "some", "with",
            "good", "best", "what", "which", "products", "product", "accessories", "equipment", "buy");
    private final ProductRepository products;
    private final OllamaClient ollama;
    private final boolean enabled;
    private final Semaphore generation = new Semaphore(1);

    public ChatService(ProductRepository products, OllamaClient ollama,
                       @Value("${commerce.ai.enabled:false}") boolean enabled) {
        this.products = products;
        this.ollama = ollama;
        this.enabled = enabled;
    }

    public boolean enabled() { return enabled; }

    public ChatReply ask(String question) {
        if (question == null || question.isBlank() || question.length() > 500)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Enter a question of 1–500 characters.");
        if (!enabled)
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "The optional local assistant is disabled.");
        if (!generation.tryAcquire())
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "The assistant is busy. Try again shortly.");
        try {
            List<Product> candidates = retrieve(question);
            if (candidates.isEmpty())
                return new ChatReply("I couldn't find an available product matching that request. Try a different item or budget.", List.of());
            JsonNode reply = ollama.recommend(question, candidates);
            if (reply == null || !reply.path("answer").isTextual() || reply.path("answer").asText().isBlank()
                    || !reply.path("productIds").isArray())
                throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "The local model returned an invalid answer. Try again.");
            Map<Long, Product> allowed = new HashMap<>();
            candidates.forEach(p -> allowed.put(p.id(), p));
            List<Product> picks = new ArrayList<>();
            Set<Long> seen = new HashSet<>();
            for (JsonNode node : reply.path("productIds")) {
                if (picks.size() >= 4) break;
                if (node.isIntegralNumber() && node.canConvertToLong()
                        && allowed.containsKey(node.asLong()) && seen.add(node.asLong()))
                    picks.add(allowed.get(node.asLong()));
            }
            // Product cards are always server-validated; never trust model-invented IDs or prices.
            if (picks.isEmpty()) return new ChatReply("I couldn't identify a suitable recommendation from the available products.", List.of());
            String answer = reply.path("answer").asText().strip();
            return new ChatReply(answer.substring(0, Math.min(answer.length(), 1000)), picks);
        } finally {
            generation.release();
        }
    }

    // Small catalog MVP: deterministic keyword matching, per-item budget, no embeddings.
    List<Product> retrieve(String question) {
        String lower = question.toLowerCase(Locale.ROOT);
        Set<String> terms = words(lower);
        terms.removeAll(STOP_WORDS);
        Long max = budget(question);
        boolean general = lower.matches(".*\\b(setup|workspace|desk|developer|developers|coding|programming|engineer|office|work from home|accessories|equipment)\\b.*")
                || (terms.isEmpty() && max != null);
        return products.findAvailable().stream()
                .filter(p -> max == null || p.priceCents() <= max)
                .map(p -> new Match(p, score(p, terms)))
                .filter(m -> m.score() > 0 || general)
                .sorted(Comparator.comparingInt(Match::score).reversed().thenComparingLong(m -> m.product().id()))
                .limit(6).map(Match::product).toList();
    }

    private static int score(Product product, Set<String> terms) {
        Set<String> names = words(product.name());
        Set<String> descriptions = words(product.description());
        return terms.stream().mapToInt(t -> names.contains(t) ? 4 : descriptions.contains(t) ? 1 : 0).sum();
    }

    private static Set<String> words(String text) {
        Set<String> result = new HashSet<>();
        for (String word : text.toLowerCase(Locale.ROOT).split("[^a-z0-9]+")) {
            if (word.length() > 1 && !word.matches("[0-9]+")) {
                // A small plural normalizer keeps "keyboards" and "keyboard" equivalent.
                if (word.length() > 3 && word.endsWith("s") && !word.endsWith("ss")) word = word.substring(0, word.length() - 1);
                result.add(word);
            }
        }
        return result;
    }

    private static Long budget(String question) {
        var match = BUDGET.matcher(question);
        if (!match.find()) {
            match = DOLLAR_BUDGET.matcher(question);
            if (!match.find()) return null;
        }
        return new BigDecimal(match.group(1)).movePointRight(2).longValueExact();
    }

    private record Match(Product product, int score) {}
    public record ChatReply(String answer, List<Product> products) {}
}

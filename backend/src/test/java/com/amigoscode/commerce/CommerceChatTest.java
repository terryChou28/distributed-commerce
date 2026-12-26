package com.amigoscode.commerce;

import com.amigoscode.commerce.ai.OllamaClient;
import com.amigoscode.commerce.model.CommerceModels.Product;
import com.amigoscode.commerce.repository.ProductRepository;
import com.amigoscode.commerce.service.ChatService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class CommerceChatTest {
    private final Product keyboard = new Product(1, "Compact Keyboard", "Wireless mechanical keyboard", 8900);
    private final Product mouse = new Product(2, "Wireless Mouse", "Ergonomic mouse for coding", 4900);
    private final ProductRepository products = mock(ProductRepository.class);
    private final OllamaClient ollama = mock(OllamaClient.class);
    private final ObjectMapper json = new ObjectMapper();
    private ChatService service;

    @BeforeEach void setup() {
        when(products.findAvailable()).thenReturn(List.of(keyboard, mouse));
        service = new ChatService(products, ollama, true);
    }

    @Test void retrievesMatchingProductAndValidatesModelIds() throws Exception {
        when(ollama.recommend("keyboard under $100", List.of(keyboard)))
                .thenReturn(json.readTree("""
                        {"answer":"A compact keyboard is a good fit.","productIds":[1,999,1,2]}
                        """));
        var reply = service.ask("keyboard under $100");
        assertEquals(List.of(keyboard), reply.products());
        verify(ollama).recommend("keyboard under $100", List.of(keyboard));
    }

    @Test void noMatchDoesNotCallModel() {
        assertTrue(service.ask("keyboard under $20").products().isEmpty());
        verifyNoInteractions(ollama);
    }

    @Test void disabledAndInvalidRequestsAreRejected() {
        var disabled = new ChatService(products, ollama, false);
        assertEquals(503, assertThrows(ResponseStatusException.class, () -> disabled.ask("keyboard"))
                .getStatusCode().value());
        assertEquals(400, assertThrows(ResponseStatusException.class, () -> service.ask(" "))
                .getStatusCode().value());
        verifyNoInteractions(ollama);
    }

    @Test void unknownIdsCannotProduceRecommendation() throws Exception {
        when(ollama.recommend("mouse", List.of(mouse)))
                .thenReturn(json.readTree("{\"answer\":\"A made-up product\",\"productIds\":[999]}"));
        assertTrue(service.ask("mouse").products().isEmpty());
    }

    @Test void ollamaHttpContractUsesLocalEndpointAndGroundedCatalog() throws Exception {
        var server = com.sun.net.httpserver.HttpServer.create(new java.net.InetSocketAddress("127.0.0.1", 0), 0);
        var captured = new java.util.concurrent.atomic.AtomicReference<com.fasterxml.jackson.databind.JsonNode>();
        server.createContext("/api/chat", exchange -> {
            captured.set(json.readTree(exchange.getRequestBody()));
            byte[] body = json.writeValueAsBytes(java.util.Map.of("message", java.util.Map.of("content",
                    "{\"answer\":\"Keyboard\",\"productIds\":[1]}")));
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            try (var output = exchange.getResponseBody()) { output.write(body); }
        });
        server.start();
        try {
            var client = new OllamaClient(json, "http://127.0.0.1:" + server.getAddress().getPort(), "llama3.2:3b");
            assertEquals(1, client.recommend("keyboard", List.of(keyboard)).path("productIds").get(0).asInt());
            var sent = captured.get();
            assertEquals("llama3.2:3b", sent.path("model").asText());
            assertFalse(sent.path("stream").asBoolean());
            assertEquals(1, json.readTree(sent.path("messages").get(1).path("content").asText()).path("catalog").size());
        } finally { server.stop(0); }
    }

    @Test void generationFailureReleasesPermitForNextRequest() throws Exception {
        when(ollama.recommend("mouse", List.of(mouse)))
                .thenThrow(new ResponseStatusException(org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE))
                .thenReturn(json.readTree("{\"answer\":\"Mouse\",\"productIds\":[2]}"));
        assertThrows(ResponseStatusException.class, () -> service.ask("mouse"));
        assertEquals(List.of(mouse), service.ask("mouse").products());
    }
}

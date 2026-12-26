package com.amigoscode.commerce;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.http.MediaType;

import java.util.Map;
import java.util.List;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:commerce_api;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
        "spring.datasource.username=sa", "spring.datasource.password=",
        "commerce.cache.enabled=false", "commerce.sqs.enabled=false", "commerce.ai.enabled=false"
})
@AutoConfigureMockMvc
class CommerceApiTest {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;

    @Test void authenticatedCheckoutAndIsolation() throws Exception {
        String first = register("one@example.invalid");
        String second = register("two@example.invalid");
        var login = mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("username", "one@example.invalid", "password", "demo-password"))))
                .andExpect(status().isOk()).andReturn().getResponse().getHeader("Authorization");
        assertNotNull(login);
        mvc.perform(get("/api/v1/products")).andExpect(status().isOk());
        mvc.perform(get("/api/v1/orders")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/orders").header("Authorization", "Bearer invalid")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/customers").header("Authorization", "Bearer " + first)).andExpect(status().isForbidden());
        String body = json.writeValueAsString(Map.of("items", List.of(Map.of("productId", 1, "quantity", 1))));
        var res = mvc.perform(post("/api/v1/orders").header("Authorization", "Bearer " + first)
                .header("Idempotency-Key", "api-test-repeat").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.status").value("PENDING"))
                .andReturn().getResponse();
        String order = json.readTree(res.getContentAsString()).get("id").asText();
        mvc.perform(post("/api/v1/orders").header("Authorization", "Bearer " + login)
                        .header("Idempotency-Key", "api-test-repeat").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk()).andExpect(jsonPath("$.id").value(order));
        mvc.perform(get("/api/v1/orders/" + order).header("Authorization", "Bearer " + second))
                .andExpect(status().isNotFound());
    }

    @Test void assistantIsOptionalAndRequiresAuthentication() throws Exception {
        mvc.perform(get("/api/v1/chat/status"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.enabled").value(false));
        String body = json.writeValueAsString(Map.of("question", "keyboard"));
        mvc.perform(post("/api/v1/chat").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/chat").header("Authorization", "Bearer " + register("chat@example.invalid"))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isServiceUnavailable());
    }

    String register(String email) throws Exception {
        String token = mvc.perform(post("/api/v1/customers").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("name", "Demo", "email", email, "password", "demo-password"))))
                .andExpect(status().isOk()).andReturn().getResponse().getHeader("Authorization");
        assertNotNull(token);
        return token;
    }
}

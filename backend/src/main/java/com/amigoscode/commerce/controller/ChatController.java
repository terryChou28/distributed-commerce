package com.amigoscode.commerce.controller;

import com.amigoscode.commerce.service.ChatService;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/v1/chat")
public class ChatController {
    private final ChatService chat;

    public ChatController(ChatService chat) { this.chat = chat; }

    @GetMapping("/status")
    public Map<String, Boolean> status() { return Map.of("enabled", chat.enabled()); }

    @PostMapping
    public ChatService.ChatReply ask(@RequestBody Question request) {
        return chat.ask(request.question());
    }

    public record Question(String question) {}
}

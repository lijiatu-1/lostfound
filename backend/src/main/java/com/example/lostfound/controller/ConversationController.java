package com.example.lostfound.controller;

import com.example.lostfound.service.ConversationService;
import com.example.lostfound.util.RequestId;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import java.util.Map;

@RestController
@RequestMapping("/api/conversations")
public class ConversationController {
    private final ConversationService conversations;

    public ConversationController(ConversationService conversations) {
        this.conversations = conversations;
    }

    @GetMapping
    public ResponseEntity<?> list(@RequestAttribute("userId") Long userId) {
        return ResponseEntity.ok(Map.of("conversations", conversations.listForUser(userId)));
    }

    @GetMapping("/{id}/messages")
    public ResponseEntity<?> messages(@RequestAttribute("userId") Long userId,
                                      @PathVariable Long id,
                                      @RequestParam(defaultValue = "50") int limit,
                                      @RequestParam(required = false) Long beforeId) {
        ConversationService.MessagePage page = conversations.listMessages(id, userId, limit, beforeId);
        return ResponseEntity.ok(Map.of(
                "conversation", conversations.requireParticipant(id, userId),
                "messages", page.messages(), "hasMore", page.hasMore()));
    }

    @PostMapping("/{id}/messages")
    public ResponseEntity<?> send(@RequestAttribute("userId") Long userId,
                                  @PathVariable Long id, @RequestBody Map<String, String> body) {
        return ResponseEntity.ok(Map.of("success", true,
                "message", conversations.send(id, userId, body.get("content"))));
    }

    @PostMapping("/{id}/read")
    public ResponseEntity<?> read(@RequestAttribute("userId") Long userId, @PathVariable Long id,
                                  @RequestBody Map<String, Object> body) {
        if (body.size() != 1 || body.get("messageId") == null) {
            throw new IllegalArgumentException("仅接受已显示的 messageId");
        }
        conversations.markRead(id, userId, RequestId.fromNumberOrString(body.get("messageId"), "messageId"));
        return ResponseEntity.ok(Map.of("success", true));
    }
}

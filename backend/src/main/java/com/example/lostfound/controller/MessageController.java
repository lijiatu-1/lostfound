package com.example.lostfound.controller;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.example.lostfound.entity.Message;
import com.example.lostfound.service.MessageService;
import com.example.lostfound.service.ConversationService;
import com.example.lostfound.util.JwtUtil;
import com.example.lostfound.util.ContactRedaction;
import com.example.lostfound.util.RequestId;
import org.springframework.beans.BeanUtils;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.HashMap;
import java.util.Map;

@RestController
@RequestMapping("/api/messages")
public class MessageController {

    private final MessageService messageService;
    private final ConversationService conversationService;
    private final JwtUtil jwtUtil;

    public MessageController(MessageService messageService, ConversationService conversationService, JwtUtil jwtUtil) {
        this.messageService = messageService;
        this.conversationService = conversationService;
        this.jwtUtil = jwtUtil;
    }

    @GetMapping
    public ResponseEntity<Map<String, Object>> getMessages(
            @RequestHeader("Authorization") String token,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int pageSize) {
        Long userId = jwtUtil.getUserIdFromToken(jwtUtil.extractToken(token));
        Page<Message> result = messageService.findByReceiverId(userId,
                Math.max(page, 1), Math.min(Math.max(pageSize, 1), 100));
        Map<String, Object> response = new HashMap<>();
        response.put("messages", result.getRecords().stream().map(message -> {
            Message view = new Message();
            BeanUtils.copyProperties(message, view);
            view.setTitle(ContactRedaction.maskPhone(view.getTitle()));
            view.setContent(ContactRedaction.maskPhone(view.getContent()));
            return view;
        }).toList());
        response.put("total", result.getTotal());
        response.put("page", result.getCurrent());
        response.put("pageSize", result.getSize());
        return ResponseEntity.ok(response);
    }

    @GetMapping("/count")
    public ResponseEntity<Map<String, Object>> getUnreadCount(@RequestHeader("Authorization") String token) {
        Long userId = jwtUtil.getUserIdFromToken(jwtUtil.extractToken(token));
        Integer notificationCount = messageService.countUnread(userId);
        long conversationCount = conversationService.countUnread(userId);
        
        Map<String, Object> response = new HashMap<>();
        response.put("count", notificationCount + conversationCount);
        response.put("notificationCount", notificationCount);
        response.put("conversationCount", conversationCount);
        
        return ResponseEntity.ok(response);
    }

    @PostMapping("/{id}/read")
    public ResponseEntity<Map<String, Object>> markAsRead(
            @RequestHeader("Authorization") String token,
            @PathVariable Long id) {
        
        Long userId = jwtUtil.getUserIdFromToken(jwtUtil.extractToken(token));
        Message message = messageService.findById(id);

        if (message == null || !message.getReceiverId().equals(userId)) {
            Map<String, Object> error = new HashMap<>();
            error.put("success", false);
            error.put("message", "消息不存在");
            return ResponseEntity.status(404).body(error);
        }

        if (message.getIsRead() != null && message.getIsRead()) {
            Map<String, Object> response = new HashMap<>();
            response.put("success", true);
            response.put("message", "消息已读");
            return ResponseEntity.ok(response);
        }

        messageService.markAsRead(id);
        
        Map<String, Object> response = new HashMap<>();
        response.put("success", true);
        response.put("message", "已标记为已读");
        
        return ResponseEntity.ok(response);
    }

    @PostMapping("/read-all")
    public ResponseEntity<Map<String, Object>> markAllAsRead(
            @RequestHeader("Authorization") String token,
            @RequestBody Map<String, Object> body) {
        Long userId = jwtUtil.getUserIdFromToken(jwtUtil.extractToken(token));
        long maxId = RequestId.fromNumberOrString(body == null ? null : body.get("maxId"), "maxId");
        messageService.markAllAsRead(userId, maxId);

        Map<String, Object> response = new HashMap<>();
        response.put("success", true);
        response.put("message", "全部已标记为已读");

        return ResponseEntity.ok(response);
    }
}

package com.example.lostfound.controller;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.example.lostfound.entity.Message;
import com.example.lostfound.service.ConversationService;
import com.example.lostfound.service.MessageService;
import com.example.lostfound.util.JwtUtil;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class MessagePrivacyTest {
    @Test
    void masksHistoricalNotificationBeforeReturningWithoutChangingStoredEntity() {
        MessageService messages = mock(MessageService.class);
        JwtUtil jwt = mock(JwtUtil.class);
        MessageController controller = new MessageController(messages, mock(ConversationService.class), jwt);
        when(jwt.extractToken("Bearer token")).thenReturn("token");
        when(jwt.getUserIdFromToken("token")).thenReturn(7L);
        Message stored = new Message();
        stored.setId(3L);
        stored.setTitle("联系 138 0000 0000");
        stored.setContent("旧物品：139-0000-0000");
        Page<Message> page = new Page<>(1, 20);
        page.setRecords(List.of(stored));
        page.setTotal(1);
        when(messages.findByReceiverId(7L, 1, 20)).thenReturn(page);

        var response = controller.getMessages("Bearer token", 1, 20);

        @SuppressWarnings("unchecked")
        List<Message> returned = (List<Message>) response.getBody().get("messages");
        assertThat(returned).hasSize(1);
        assertThat(returned.get(0).getTitle()).isEqualTo("联系 [已隐藏联系方式]");
        assertThat(returned.get(0).getContent()).isEqualTo("旧物品：[已隐藏联系方式]");
        assertThat(stored.getTitle()).isEqualTo("联系 138 0000 0000");
        assertThat(stored.getContent()).isEqualTo("旧物品：139-0000-0000");
    }
}

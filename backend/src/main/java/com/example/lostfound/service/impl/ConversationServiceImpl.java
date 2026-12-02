package com.example.lostfound.service.impl;

import com.example.lostfound.entity.Application;
import com.example.lostfound.entity.ChatMessage;
import com.example.lostfound.entity.Conversation;
import com.example.lostfound.entity.Item;
import com.example.lostfound.mapper.ChatMessageMapper;
import com.example.lostfound.mapper.ConversationMapper;
import com.example.lostfound.mapper.ItemMapper;
import com.example.lostfound.service.ConversationService;
import com.example.lostfound.util.ContactRedaction;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

@Service
public class ConversationServiceImpl implements ConversationService {
    private final ConversationMapper conversations;
    private final ChatMessageMapper messages;
    private final ItemMapper items;

    public ConversationServiceImpl(ConversationMapper conversations, ChatMessageMapper messages, ItemMapper items) {
        this.conversations = conversations;
        this.messages = messages;
        this.items = items;
    }

    @Override
    public Conversation createForAcceptedApplication(Application application, Long publisherId) {
        Conversation conversation = new Conversation();
        conversation.setItemId(application.getItemId());
        conversation.setApplicationId(application.getId());
        conversation.setPublisherId(publisherId);
        conversation.setApplicantId(application.getApplicantId());
        conversation.setStatus("open");
        conversation.setPublisherReadId(0L);
        conversation.setApplicantReadId(0L);
        conversation.setCreatedAt(LocalDateTime.now());
        conversations.insert(conversation);
        return conversation;
    }

    @Override
    public List<Conversation> listForUser(Long userId) {
        List<Conversation> result = conversations.listForUserByActivity(userId);
        result.forEach(this::addItemTitle);
        return result;
    }

    @Override
    public Conversation requireParticipant(Long conversationId, Long userId) {
        Conversation conversation = conversations.selectById(conversationId);
        if (conversation == null || (!userId.equals(conversation.getPublisherId())
                && !userId.equals(conversation.getApplicantId()))) {
            throw new SecurityException("会话不存在或无权访问");
        }
        addItemTitle(conversation);
        return conversation;
    }

    @Override
    public MessagePage listMessages(Long conversationId, Long userId, int limit, Long beforeId) {
        requireParticipant(conversationId, userId);
        if (beforeId != null && beforeId <= 0) throw new IllegalArgumentException("beforeId 无效");
        int safeLimit = Math.min(Math.max(limit, 1), 100);
        List<ChatMessage> fetched = beforeId == null
                ? messages.recent(conversationId, safeLimit + 1)
                : messages.before(conversationId, beforeId, safeLimit + 1);
        boolean hasMore = fetched.size() > safeLimit;
        List<ChatMessage> result = new ArrayList<>(hasMore ? fetched.subList(0, safeLimit) : fetched);
        Collections.reverse(result);
        return new MessagePage(result, hasMore);
    }

    @Override
    @Transactional
    public ChatMessage send(Long conversationId, Long userId, String content) {
        if (content == null || content.isBlank() || content.length() > 2000) {
            throw new IllegalArgumentException("消息内容需为 1 到 2000 字");
        }
        Conversation conversation = conversations.lockById(conversationId);
        if (conversation == null || (!userId.equals(conversation.getPublisherId())
                && !userId.equals(conversation.getApplicantId()))) {
            throw new SecurityException("会话不存在或无权访问");
        }
        Item item = items.selectById(conversation.getItemId());
        if (!"open".equals(conversation.getStatus()) || item == null || !"processing".equals(item.getStatus())) {
            throw new IllegalStateException("会话已关闭，不能继续发送");
        }
        ChatMessage message = new ChatMessage();
        message.setConversationId(conversationId);
        message.setSenderId(userId);
        message.setContent(content.trim());
        message.setCreatedAt(LocalDateTime.now());
        messages.insert(message);
        // A send acknowledgement proves only that this outgoing message was stored.
        // Advancing the cursor here would also mark unseen incoming messages read.
        // Own messages are excluded by unread queries; only markRead may move it.
        return message;
    }

    @Override
    @Transactional
    public void markRead(Long conversationId, Long userId, Long messageId) {
        Conversation conversation = requireParticipant(conversationId, userId);
        if (messageId == null || messageId <= 0) {
            throw new IllegalArgumentException("messageId 无效");
        }
        ChatMessage seen = messages.selectById(messageId);
        if (seen == null || !conversationId.equals(seen.getConversationId())) {
            throw new IllegalArgumentException("消息不属于当前会话");
        }
        // Never advance the cursor to the client's own message or an arbitrary
        // large id; clamp to the latest incoming message at or before the receipt.
        Long incomingId = messages.maxIncomingIdAtOrBefore(conversationId, messageId, userId);
        if (incomingId == null || incomingId <= 0) {
            return;
        }
        if (userId.equals(conversation.getPublisherId())) {
            conversations.markPublisherRead(conversationId, incomingId);
        } else {
            conversations.markApplicantRead(conversationId, incomingId);
        }
    }

    @Override
    @Transactional
    public void closeByItemId(Long itemId) {
        conversations.closeByItemId(itemId);
    }

    @Override
    public long countUnread(Long userId) {
        return conversations.countUnread(userId);
    }

    private void addItemTitle(Conversation conversation) {
        Item item = items.selectById(conversation.getItemId());
        conversation.setItemTitle(item == null ? "物品已移除" : ContactRedaction.maskPhone(item.getTitle()));
    }
}

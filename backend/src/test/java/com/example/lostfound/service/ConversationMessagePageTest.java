package com.example.lostfound.service;

import com.example.lostfound.entity.ChatMessage;
import com.example.lostfound.entity.Conversation;
import com.example.lostfound.entity.Item;
import com.example.lostfound.mapper.ChatMessageMapper;
import com.example.lostfound.mapper.ConversationMapper;
import com.example.lostfound.mapper.ItemMapper;
import com.example.lostfound.service.impl.ConversationServiceImpl;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

class ConversationMessagePageTest {
    private final ConversationMapper conversations = mock(ConversationMapper.class);
    private final ChatMessageMapper messages = mock(ChatMessageMapper.class);
    private final ItemMapper items = mock(ItemMapper.class);
    private final ConversationServiceImpl service = new ConversationServiceImpl(conversations, messages, items);

    private void participant() {
        Conversation conversation = new Conversation();
        conversation.setId(3L);
        conversation.setItemId(9L);
        conversation.setPublisherId(7L);
        conversation.setApplicantId(8L);
        when(conversations.selectById(3L)).thenReturn(conversation);
        when(items.selectById(9L)).thenReturn(new Item());
    }

    private ChatMessage message(long id) {
        ChatMessage result = new ChatMessage();
        result.setId(id);
        return result;
    }

    @Test
    void recentPageReturnsAscendingMessagesAndHasMore() {
        participant();
        when(messages.recent(3L, 3)).thenReturn(List.of(message(5), message(4), message(3)));

        ConversationService.MessagePage page = service.listMessages(3L, 7L, 2, null);

        assertThat(page.messages()).extracting(ChatMessage::getId).containsExactly(4L, 5L);
        assertThat(page.hasMore()).isTrue();
        verify(messages).recent(3L, 3);
    }

    @Test
    void olderPageUsesExclusiveCursorAndRejectsNonParticipant() {
        participant();
        when(messages.before(3L, 4L, 3)).thenReturn(List.of(message(3), message(2)));

        ConversationService.MessagePage page = service.listMessages(3L, 8L, 2, 4L);

        assertThat(page.messages()).extracting(ChatMessage::getId).containsExactly(2L, 3L);
        assertThat(page.hasMore()).isFalse();
        assertThatThrownBy(() -> service.listMessages(3L, 99L, 2, 4L))
                .isInstanceOf(SecurityException.class);
        verify(messages).before(3L, 4L, 3);
        verifyNoMoreInteractions(messages);
    }

    @Test
    void invalidCursorIsRejectedAfterAuthorization() {
        participant();
        assertThatThrownBy(() -> service.listMessages(3L, 7L, 50, 0L))
                .isInstanceOf(IllegalArgumentException.class);
        verifyNoInteractions(messages);
    }

    @Test
    void masksPhoneInHistoricalConversationItemTitle() {
        participant();
        Item item = new Item();
        item.setTitle("黑色耳机 联系 138-0000-0000");
        when(items.selectById(9L)).thenReturn(item);

        Conversation result = service.requireParticipant(3L, 7L);

        assertThat(result.getItemTitle()).isEqualTo("黑色耳机 联系 [已隐藏联系方式]");
        assertThat(item.getTitle()).isEqualTo("黑色耳机 联系 138-0000-0000");
    }

    @Test
    void sendingByEitherParticipantNeverAdvancesTheirReadCursor() {
        Conversation conversation = new Conversation();
        conversation.setId(3L);
        conversation.setItemId(9L);
        conversation.setPublisherId(7L);
        conversation.setApplicantId(8L);
        conversation.setStatus("open");
        when(conversations.lockById(3L)).thenReturn(conversation);
        Item item = new Item();
        item.setStatus("processing");
        when(items.selectById(9L)).thenReturn(item);
        doAnswer(invocation -> {
            ChatMessage outgoing = invocation.getArgument(0);
            outgoing.setId(100L);
            return 1;
        }).when(messages).insert(any(ChatMessage.class));

        for (long sender : new long[]{7L, 8L}) {
            ChatMessage result = service.send(3L, sender, "  自己发送的消息  ");
            assertThat(result.getSenderId()).isEqualTo(sender);
            assertThat(result.getContent()).isEqualTo("自己发送的消息");
            assertThat(result.getId()).isEqualTo(100L);
        }
        verify(messages, times(2)).insert(any(ChatMessage.class));
        verify(conversations, never()).markPublisherRead(anyLong(), anyLong());
        verify(conversations, never()).markApplicantRead(anyLong(), anyLong());
    }

    @Test
    void markReadClampsToTheLatestIncomingMessageAtOrBeforeTheReceipt() {
        participant();
        ChatMessage own = message(52);
        own.setConversationId(3L);
        when(messages.selectById(52L)).thenReturn(own);
        when(messages.maxIncomingIdAtOrBefore(3L, 52L, 7L)).thenReturn(51L);

        service.markRead(3L, 7L, 52L);

        verify(conversations).markPublisherRead(3L, 51L);
        verify(conversations, never()).markPublisherRead(3L, 52L);
        verify(messages).selectById(52L);
        verify(messages).maxIncomingIdAtOrBefore(3L, 52L, 7L);
    }

    @Test
    void markReadWithoutAnEarlierIncomingMessageIsASuccessfulNoOp() {
        participant();
        ChatMessage own = message(54);
        own.setConversationId(3L);
        when(messages.selectById(54L)).thenReturn(own);
        when(messages.maxIncomingIdAtOrBefore(3L, 54L, 8L)).thenReturn(null);

        service.markRead(3L, 8L, 54L);

        verify(conversations, never()).markPublisherRead(anyLong(), anyLong());
        verify(conversations, never()).markApplicantRead(anyLong(), anyLong());
    }

    @Test
    void cannotMarkAMessageFromAnotherConversationAsRead() {
        participant();
        ChatMessage elsewhere = message(53);
        elsewhere.setConversationId(4L);
        when(messages.selectById(53L)).thenReturn(elsewhere);

        assertThatThrownBy(() -> service.markRead(3L, 7L, 53L))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.markRead(3L, 7L, 0L))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.markRead(3L, 99L, 52L))
                .isInstanceOf(SecurityException.class);
        verify(conversations, never()).markPublisherRead(anyLong(), anyLong());
        verify(conversations, never()).markApplicantRead(anyLong(), anyLong());
    }
}

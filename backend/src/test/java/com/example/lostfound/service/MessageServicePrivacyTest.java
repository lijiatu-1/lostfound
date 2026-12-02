package com.example.lostfound.service;

import com.example.lostfound.entity.Message;
import com.example.lostfound.mapper.MessageMapper;
import com.example.lostfound.service.impl.MessageServiceImpl;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class MessageServicePrivacyTest {
    @Test
    void masksPhoneInNewApplicationAndSystemNotifications() {
        MessageMapper mapper = mock(MessageMapper.class);
        MessageServiceImpl service = new MessageServiceImpl(mapper);

        service.sendClaimApplyMessage(7L, 9L, "张同学 138 0000 0000");
        service.sendSystemNotice(7L, "申请通过", "物品 139-0000-0000 已进入处理");

        ArgumentCaptor<Message> inserted = ArgumentCaptor.forClass(Message.class);
        verify(mapper, times(2)).insert(inserted.capture());
        assertThat(inserted.getAllValues().get(0).getTitle())
                .isEqualTo("张同学 [已隐藏联系方式]申请认领您的物品");
        assertThat(inserted.getAllValues().get(0).getContent())
                .contains("[已隐藏联系方式]").doesNotContain("138 0000 0000");
        assertThat(inserted.getAllValues().get(1).getContent())
                .isEqualTo("物品 [已隐藏联系方式] 已进入处理");
    }
}

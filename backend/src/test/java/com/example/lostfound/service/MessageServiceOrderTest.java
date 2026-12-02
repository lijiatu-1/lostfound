package com.example.lostfound.service;

import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.example.lostfound.mapper.MessageMapper;
import com.example.lostfound.service.impl.MessageServiceImpl;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class MessageServiceOrderTest {

    @Test
    @SuppressWarnings({"rawtypes", "unchecked"})
    void notificationPagesUseIdAsTheSecondarySortForSameSecondRows() {
        MessageMapper mapper = mock(MessageMapper.class);
        when(mapper.selectPage(any(Page.class), any(Wrapper.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        new MessageServiceImpl(mapper).findByReceiverId(7L, 1, 20);

        ArgumentCaptor<Wrapper> captor = ArgumentCaptor.forClass(Wrapper.class);
        verify(mapper).selectPage(any(Page.class), captor.capture());
        QueryWrapper<?> query = (QueryWrapper<?>) captor.getValue();
        assertThat(query.getSqlSegment()).contains("ORDER BY created_at DESC,id DESC");
        assertThat(query.getParamNameValuePairs().values()).contains(7L);
    }
}

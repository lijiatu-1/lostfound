package com.example.lostfound.service;

import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.example.lostfound.mapper.ItemMapper;
import com.example.lostfound.service.impl.ItemServiceImpl;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ItemServiceSearchTest {

    @Test
    @SuppressWarnings({"rawtypes", "unchecked"})
    void keywordSearchRetainsTypeAndCategoryFilters() {
        ItemMapper mapper = mock(ItemMapper.class);
        when(mapper.selectPage(any(Page.class), any(Wrapper.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        new ItemServiceImpl(mapper).search("校园卡", "lost", "证件卡片", 1, 20);

        org.mockito.ArgumentCaptor<Wrapper> captor = org.mockito.ArgumentCaptor.forClass(Wrapper.class);
        verify(mapper).selectPage(any(Page.class), captor.capture());
        QueryWrapper<?> query = (QueryWrapper<?>) captor.getValue();
        assertThat(query.getSqlSegment()).contains("title", "status", "type", "category");
        assertThat(query.getSqlSegment()).contains("ORDER BY created_at DESC,id DESC");
        assertThat(query.getParamNameValuePairs().values()).contains("%校园卡%", "active", "lost", "证件卡片");
    }

    @Test
    @SuppressWarnings({"rawtypes", "unchecked"})
    void myPostsFilterIsAppliedBeforePagination() {
        ItemMapper mapper = mock(ItemMapper.class);
        when(mapper.selectPage(any(Page.class), any(Wrapper.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        new ItemServiceImpl(mapper).findByPublisherId(7L, "resolved", 2, 20);

        org.mockito.ArgumentCaptor<Wrapper> captor = org.mockito.ArgumentCaptor.forClass(Wrapper.class);
        verify(mapper).selectPage(any(Page.class), captor.capture());
        QueryWrapper<?> query = (QueryWrapper<?>) captor.getValue();
        assertThat(query.getSqlSegment()).contains("publisher_id", "status");
        assertThat(query.getSqlSegment()).contains("ORDER BY created_at DESC,id DESC");
        assertThat(query.getParamNameValuePairs().values()).contains(7L, "resolved", "deleted");
    }
}

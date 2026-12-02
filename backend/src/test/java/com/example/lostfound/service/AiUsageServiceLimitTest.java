package com.example.lostfound.service;

import com.example.lostfound.mapper.AiUsageMapper;
import com.example.lostfound.service.impl.AiUsageServiceImpl;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AiUsageServiceLimitTest {

    @Test
    void configuredLimitCannotExceedConsentedFiveRequests() {
        AiUsageMapper mapper = mock(AiUsageMapper.class);
        when(mapper.lastConsumedCount()).thenReturn(1L);

        boolean consumed = new AiUsageServiceImpl(mapper, 99).tryConsume(7L);

        assertThat(consumed).isTrue();
        verify(mapper).consumeUpToLimit(eq(7L), any(LocalDate.class), eq(5));
    }

    @Test
    void configuredLowerLimitIsApplied() {
        AiUsageMapper mapper = mock(AiUsageMapper.class);
        when(mapper.lastConsumedCount()).thenReturn(1L);

        boolean consumed = new AiUsageServiceImpl(mapper, 2).tryConsume(7L);

        assertThat(consumed).isTrue();
        verify(mapper).consumeUpToLimit(eq(7L), any(LocalDate.class), eq(2));
    }
}

package com.example.lostfound.service.impl;

import com.example.lostfound.mapper.AiUsageMapper;
import com.example.lostfound.service.AiUsageService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.ZoneId;

@Service
public class AiUsageServiceImpl implements AiUsageService {

    private final AiUsageMapper aiUsageMapper;
    private final int dailyLimit;

    public AiUsageServiceImpl(AiUsageMapper aiUsageMapper,
                              @Value("${ai.daily-limit:5}") int dailyLimit) {
        this.aiUsageMapper = aiUsageMapper;
        // The consented transfer scope is at most five images per person and day.
        this.dailyLimit = Math.max(1, Math.min(5, dailyLimit));
    }

    @Override
    @Transactional
    public boolean tryConsume(Long userId) {
        if (userId == null) {
            return false;
        }
        LocalDate today = LocalDate.now(ZoneId.of("Asia/Shanghai"));
        aiUsageMapper.consumeUpToLimit(userId, today, dailyLimit);
        return aiUsageMapper.lastConsumedCount() != 0;
    }
}

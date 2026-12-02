package com.example.lostfound.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.example.lostfound.entity.AiUsage;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.time.LocalDate;

@Mapper
public interface AiUsageMapper extends BaseMapper<AiUsage> {

    /**
     * One statement serializes both the first use and later increments on the
     * composite primary key. LAST_INSERT_ID(expr) records this call's outcome
     * on the transaction's connection: 0 means the daily cap was reached.
     */
    @Insert("INSERT INTO ai_usage (user_id, usage_date, request_count) "
            + "VALUES (#{userId}, #{usageDate}, LAST_INSERT_ID(1)) "
            + "ON DUPLICATE KEY UPDATE request_count = "
            + "IF(request_count < #{limit}, LAST_INSERT_ID(request_count + 1), "
            + "request_count + LAST_INSERT_ID(0))")
    int consumeUpToLimit(@Param("userId") Long userId,
                         @Param("usageDate") LocalDate usageDate,
                         @Param("limit") int limit);

    @Select("SELECT LAST_INSERT_ID()")
    long lastConsumedCount();
}

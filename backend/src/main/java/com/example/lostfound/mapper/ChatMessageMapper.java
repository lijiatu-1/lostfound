package com.example.lostfound.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.example.lostfound.entity.ChatMessage;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import java.util.List;

@Mapper
public interface ChatMessageMapper extends BaseMapper<ChatMessage> {
    @Select("SELECT * FROM chat_messages WHERE conversation_id = #{conversationId} ORDER BY id DESC LIMIT #{limit}")
    List<ChatMessage> recent(@Param("conversationId") Long conversationId, @Param("limit") int limit);

    @Select("SELECT * FROM chat_messages WHERE conversation_id = #{conversationId} AND id < #{beforeId} ORDER BY id DESC LIMIT #{limit}")
    List<ChatMessage> before(@Param("conversationId") Long conversationId,
                             @Param("beforeId") Long beforeId, @Param("limit") int limit);

    @Select("SELECT MAX(id) FROM chat_messages WHERE conversation_id = #{conversationId} "
            + "AND id <= #{messageId} AND sender_id <> #{userId}")
    Long maxIncomingIdAtOrBefore(@Param("conversationId") Long conversationId,
                                  @Param("messageId") Long messageId,
                                  @Param("userId") Long userId);
}

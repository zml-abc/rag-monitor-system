package com.ragmonitor.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.ragmonitor.model.WeComMessage;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDateTime;

@Mapper
public interface WeComMessageMapper extends BaseMapper<WeComMessage> {
    /** 返回 1 表示首次收到，0 表示重复消息。 */
    @Insert("INSERT IGNORE INTO wecom_message "
            + "(msg_id, chat_id, chat_type, user_id, content, status, created_at) VALUES "
            + "(#{msgId}, #{chatId}, #{chatType}, #{userId}, #{content}, #{status}, #{createdAt})")
    int insertIgnore(WeComMessage message);

    @Update("UPDATE wecom_message SET status = #{status} WHERE msg_id = #{msgId}")
    int updateStatus(@Param("msgId") String msgId, @Param("status") String status);

    @Delete("DELETE FROM wecom_message WHERE created_at < #{before}")
    int deleteBefore(@Param("before") LocalDateTime before);
}

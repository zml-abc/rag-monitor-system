package com.ragmonitor.model;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 智能机器人收到的群消息。
 *
 * <p>主键是企微原始 {@code msgid}，用 {@code INSERT IGNORE} 做幂等：企微断线重连后会重推
 * 当日历史消息，没有这层去重会把旧问题再答一遍。</p>
 */
@Data
@TableName("wecom_message")
public class WeComMessage {
    @TableId(type = IdType.INPUT)
    private String msgId;
    private String chatId;
    private String chatType;
    private String userId;
    private String content;
    private String status;
    private LocalDateTime createdAt;
}

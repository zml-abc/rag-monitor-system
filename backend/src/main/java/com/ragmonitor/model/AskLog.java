package com.ragmonitor.model;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("ask_log")
public class AskLog {
    @TableId(type = IdType.AUTO)
    private Long id;
    private String question;
    private String answer;
    private String reply;
    private String replyMode;
    private Double confidence;
    private String mode;
    private Long topFaqId;
    private Integer matched;
    private Long ticketId;
    private String client;
    /** 提问人（企微来源为 open_userid，展示时通过通讯录/存档解析为姓名）。 */
    private String asker;
    /** 来源会话（企微群聊为 roomid，单聊为 single:xxx），用于展示群名。 */
    private String conversation;
    private LocalDateTime createdAt;
}

package com.ragmonitor.model;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("ticket")
public class Ticket {
    @TableId(type = IdType.AUTO)
    private Long id;
    private String question;
    private String asker;
    private String conversation;
    private String channel;
    private String status;
    private String notifyState;
    private String hits;
    private String intent;
    private String subtype;
    private String notice;
    private Integer replied;
    private LocalDateTime createdAt;
    private String resolvedAnswer;
    private LocalDateTime resolvedAt;
    private Long faqId;
}

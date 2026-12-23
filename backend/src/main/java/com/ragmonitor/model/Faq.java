package com.ragmonitor.model;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("faq")
public class Faq {
    @TableId(type = IdType.AUTO)
    private Long id;
    private String code;
    private String question;
    private String answer;
    private String aliases;
    private String category;
    private String tags;
    private String source;
    private String sourceRef;
    private Integer support;
    private String status;
    private String origin;
    private String questionNorm;
    private String confidence;
    private String scope;
    private String validFrom;
    private String reviewAfter;
    private String altAnswers;
    private String conflictNote;
    private String answerSource;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}

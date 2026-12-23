package com.ragmonitor.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.ragmonitor.model.AskLog;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

@Mapper
public interface AskLogMapper extends BaseMapper<AskLog> {
    @Select("SELECT question, COUNT(*) AS n FROM ask_log WHERE matched = 0 AND created_at >= #{since} GROUP BY question ORDER BY n DESC LIMIT 10")
    List<Map<String, Object>> topMiss(@Param("since") LocalDateTime since);

    @Select("SELECT question, answer, confidence, matched, mode, client, asker, conversation, created_at FROM ask_log WHERE created_at >= #{since} ORDER BY id DESC LIMIT 20")
    List<Map<String, Object>> recent(@Param("since") LocalDateTime since);
}

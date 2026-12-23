package com.ragmonitor.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.ragmonitor.model.Faq;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

@Mapper
public interface FaqMapper extends BaseMapper<Faq> {
    @Select("SELECT category, COUNT(*) AS n FROM faq WHERE status != 'deleted' GROUP BY category ORDER BY n DESC")
    List<Map<String, Object>> categories();

    @Select("SELECT status, COUNT(*) AS n FROM faq WHERE status != 'deleted' GROUP BY status")
    List<Map<String, Object>> statusCounts();

    @Select("SELECT COUNT(*) FROM faq WHERE status != 'deleted' AND created_at >= #{since}")
    long createdSince(@Param("since") LocalDateTime since);
}

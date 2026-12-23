package com.ragmonitor.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.ragmonitor.model.Ticket;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;

import java.util.List;
import java.util.Map;

@Mapper
public interface TicketMapper extends BaseMapper<Ticket> {
    @Select("SELECT status, COUNT(*) AS n FROM ticket GROUP BY status")
    List<Map<String, Object>> statusCounts();
}

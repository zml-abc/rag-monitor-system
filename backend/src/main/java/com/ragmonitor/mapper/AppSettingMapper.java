package com.ragmonitor.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.ragmonitor.model.AppSetting;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface AppSettingMapper extends BaseMapper<AppSetting> {
}

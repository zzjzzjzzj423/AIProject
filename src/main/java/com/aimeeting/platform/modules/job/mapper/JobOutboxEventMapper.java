package com.aimeeting.platform.modules.job.mapper;

import com.aimeeting.platform.modules.job.entity.JobOutboxEvent;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface JobOutboxEventMapper extends BaseMapper<JobOutboxEvent> {
}

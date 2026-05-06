package com.aimeeting.platform.modules.meeting.mapper;

import com.aimeeting.platform.modules.meeting.entity.Meeting;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface MeetingMapper extends BaseMapper<Meeting> {
}

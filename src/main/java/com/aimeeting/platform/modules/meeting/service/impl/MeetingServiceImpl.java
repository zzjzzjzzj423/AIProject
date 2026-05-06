package com.aimeeting.platform.modules.meeting.service.impl;

import com.aimeeting.platform.common.exception.BusinessException;
import com.aimeeting.platform.modules.meeting.dto.CreateMeetingRequest;
import com.aimeeting.platform.modules.meeting.dto.MeetingPageResponse;
import com.aimeeting.platform.modules.meeting.dto.MeetingResponse;
import com.aimeeting.platform.modules.meeting.entity.Meeting;
import com.aimeeting.platform.modules.meeting.mapper.MeetingMapper;
import com.aimeeting.platform.modules.meeting.service.MeetingService;
import com.aimeeting.platform.security.service.DataPermissionService;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

@Service
public class MeetingServiceImpl implements MeetingService {

    private static final DateTimeFormatter MEETING_NO_TIME = DateTimeFormatter.ofPattern("yyyyMMddHHmmss");

    private final MeetingMapper meetingMapper;
    private final DataPermissionService dataPermissionService;

    public MeetingServiceImpl(MeetingMapper meetingMapper, DataPermissionService dataPermissionService) {
        this.meetingMapper = meetingMapper;
        this.dataPermissionService = dataPermissionService;
    }

    @Override
    public MeetingResponse createMeeting(CreateMeetingRequest request) {
        dataPermissionService.assertCanCreateMeeting(request.salesUserId(), request.createdBy());

        Meeting entity = new Meeting();
        entity.setMeetingNo(generateMeetingNo());
        entity.setTitle(request.title().trim());
        entity.setCustomerName(request.customerName().trim());
        entity.setSalesUserId(request.salesUserId());
        entity.setMeetingTime(request.meetingTime());
        entity.setSourceType(request.sourceType());
        entity.setStatus("DRAFT");
        entity.setAnalysisStatus("NOT_STARTED");
        entity.setCrmSyncStatus("NOT_SYNCED");
        entity.setArchived(Boolean.FALSE);
        entity.setCreatedBy(request.createdBy());

        int affectedRows = meetingMapper.insert(entity);
        if (affectedRows != 1 || entity.getId() == null) {
            throw new BusinessException("MEETING_CREATE_FAILED", "Failed to create meeting");
        }
        Meeting saved = meetingMapper.selectById(entity.getId());
        return toResponse(saved);
    }

    @Override
    public MeetingResponse getMeetingById(Long meetingId) {
        Meeting meeting = dataPermissionService.requireMeetingAccess(meetingId);
        return toResponse(meeting);
    }

    @Override
    public MeetingPageResponse pageMeetings(int page, int size) {
        Long currentUserId = dataPermissionService.currentUserId();
        boolean salesUser = dataPermissionService.isSales();

        Page<Meeting> queryPage = new Page<>(page, size);
        LambdaQueryWrapper<Meeting> wrapper = new LambdaQueryWrapper<Meeting>()
                .orderByDesc(Meeting::getId);
        if (salesUser) {
            wrapper.eq(Meeting::getSalesUserId, currentUserId);
        }
        Page<Meeting> result = meetingMapper.selectPage(queryPage, wrapper);
        List<MeetingResponse> records = result.getRecords().stream()
                .map(this::toResponse)
                .toList();
        return new MeetingPageResponse(result.getCurrent(), result.getSize(), result.getTotal(), records);
    }

    private MeetingResponse toResponse(Meeting meeting) {
        return new MeetingResponse(
                meeting.getId(),
                meeting.getMeetingNo(),
                meeting.getTitle(),
                meeting.getCustomerName(),
                meeting.getSalesUserId(),
                meeting.getMeetingTime(),
                meeting.getSourceType(),
                meeting.getStatus(),
                meeting.getAnalysisStatus(),
                meeting.getCrmSyncStatus(),
                meeting.getIntentionLevel(),
                meeting.getArchived(),
                meeting.getCreatedBy(),
                meeting.getCreatedAt(),
                meeting.getUpdatedAt()
        );
    }

    private String generateMeetingNo() {
        String timestamp = LocalDateTime.now().format(MEETING_NO_TIME);
        int suffix = ThreadLocalRandom.current().nextInt(1000, 10000);
        return "M" + timestamp + suffix;
    }
}

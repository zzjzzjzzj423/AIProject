package com.aimeeting.platform.security.service;

import com.aimeeting.platform.common.exception.BusinessException;
import com.aimeeting.platform.common.exception.ForbiddenException;
import com.aimeeting.platform.modules.analysis.entity.Analysis;
import com.aimeeting.platform.modules.analysis.mapper.AnalysisMapper;
import com.aimeeting.platform.modules.file.entity.MeetingFile;
import com.aimeeting.platform.modules.file.mapper.MeetingFileMapper;
import com.aimeeting.platform.modules.job.entity.MeetingJob;
import com.aimeeting.platform.modules.job.mapper.MeetingJobMapper;
import com.aimeeting.platform.modules.meeting.entity.Meeting;
import com.aimeeting.platform.modules.meeting.mapper.MeetingMapper;
import com.aimeeting.platform.security.context.CurrentRequestUser;
import com.aimeeting.platform.security.context.RequestUserContextHolder;
import org.springframework.stereotype.Service;

import java.util.Objects;

@Service
public class DataPermissionService {

    private final MeetingMapper meetingMapper;
    private final MeetingFileMapper meetingFileMapper;
    private final MeetingJobMapper meetingJobMapper;
    private final AnalysisMapper analysisMapper;

    public DataPermissionService(
            MeetingMapper meetingMapper,
            MeetingFileMapper meetingFileMapper,
            MeetingJobMapper meetingJobMapper,
            AnalysisMapper analysisMapper
    ) {
        this.meetingMapper = meetingMapper;
        this.meetingFileMapper = meetingFileMapper;
        this.meetingJobMapper = meetingJobMapper;
        this.analysisMapper = analysisMapper;
    }

    public CurrentRequestUser requireCurrentUser() {
        return RequestUserContextHolder.require();
    }

    public CurrentRequestUser currentUserOrNull() {
        return RequestUserContextHolder.get();
    }

    public boolean isSales() {
        return requireCurrentUser().isSales();
    }

    public Long currentUserId() {
        return requireCurrentUser().userId();
    }

    public Meeting requireMeetingAccess(Long meetingId) {
        Meeting meeting = meetingMapper.selectById(meetingId);
        if (meeting == null) {
            throw new BusinessException("MEETING_NOT_FOUND", "Meeting not found: " + meetingId);
        }
        assertMeetingAccess(meeting);
        return meeting;
    }

    public void assertMeetingAccess(Meeting meeting) {
        CurrentRequestUser user = requireCurrentUser();
        if (user.isSales() && !Objects.equals(meeting.getSalesUserId(), user.userId())) {
            throw new ForbiddenException("MEETING_ACCESS_DENIED", "No permission to access this meeting");
        }
    }

    public MeetingFile requireFileAccess(Long fileId) {
        MeetingFile file = meetingFileMapper.selectById(fileId);
        if (file == null) {
            throw new BusinessException("FILE_NOT_FOUND", "File not found: " + fileId);
        }
        requireMeetingAccess(file.getMeetingId());
        return file;
    }

    public MeetingJob requireJobAccess(Long jobId) {
        MeetingJob job = meetingJobMapper.selectById(jobId);
        if (job == null) {
            throw new BusinessException("JOB_NOT_FOUND", "Job not found: " + jobId);
        }
        requireMeetingAccess(job.getMeetingId());
        return job;
    }

    public Analysis requireAnalysisAccess(Long analysisId) {
        Analysis analysis = analysisMapper.selectById(analysisId);
        if (analysis == null) {
            throw new BusinessException("ANALYSIS_NOT_FOUND", "Analysis not found: " + analysisId);
        }
        requireMeetingAccess(analysis.getMeetingId());
        return analysis;
    }

    public void assertCanCreateMeeting(Long salesUserId, Long createdBy) {
        CurrentRequestUser user = requireCurrentUser();
        if (!user.isSales()) {
            return;
        }
        if (!Objects.equals(salesUserId, user.userId())) {
            throw new ForbiddenException("MEETING_CREATE_DENIED", "SALES can only assign meetings to themselves");
        }
        if (!Objects.equals(createdBy, user.userId())) {
            throw new ForbiddenException("MEETING_CREATE_DENIED", "SALES can only set createdBy as current user");
        }
    }

    public Long resolveActingUserId(Long candidateUserId, String deniedErrorCode, String deniedMessage) {
        CurrentRequestUser user = requireCurrentUser();
        if (!user.isSales()) {
            return candidateUserId == null ? user.userId() : candidateUserId;
        }
        if (candidateUserId != null && !Objects.equals(candidateUserId, user.userId())) {
            throw new ForbiddenException(deniedErrorCode, deniedMessage);
        }
        return user.userId();
    }

    public void assertCanDispatchJobs() {
        CurrentRequestUser user = currentUserOrNull();
        if (user == null) {
            return;
        }
        if (!user.isManagerOrAdmin()) {
            throw new ForbiddenException("DISPATCH_DENIED", "Only MANAGER or ADMIN can dispatch jobs");
        }
    }
}

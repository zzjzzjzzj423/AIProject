package com.aimeeting.platform.modules.job.service.impl;

import com.aimeeting.platform.common.BizConstants;
import com.aimeeting.platform.common.exception.BusinessException;
import com.aimeeting.platform.modules.job.dto.DispatchJobsResponse;
import com.aimeeting.platform.modules.job.dto.JobResponse;
import com.aimeeting.platform.modules.job.entity.MeetingJob;
import com.aimeeting.platform.modules.job.mapper.MeetingJobMapper;
import com.aimeeting.platform.modules.job.service.JobExecutionOutcome;
import com.aimeeting.platform.modules.job.service.JobExecutionResult;
import com.aimeeting.platform.modules.job.service.JobOutboxService;
import com.aimeeting.platform.modules.job.service.MeetingJobExecutorService;
import com.aimeeting.platform.modules.job.service.MeetingJobService;
import com.aimeeting.platform.modules.meeting.entity.Meeting;
import com.aimeeting.platform.modules.meeting.mapper.MeetingMapper;
import com.aimeeting.platform.security.service.DataPermissionService;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

@Service
public class MeetingJobServiceImpl implements MeetingJobService {

    private final MeetingJobMapper meetingJobMapper;
    private final MeetingMapper meetingMapper;
    private final DataPermissionService dataPermissionService;
    private final MeetingJobExecutorService meetingJobExecutorService;
    private final JobOutboxService jobOutboxService;

    public MeetingJobServiceImpl(
            MeetingJobMapper meetingJobMapper,
            MeetingMapper meetingMapper,
            DataPermissionService dataPermissionService,
            MeetingJobExecutorService meetingJobExecutorService,
            JobOutboxService jobOutboxService
    ) {
        this.meetingJobMapper = meetingJobMapper;
        this.meetingMapper = meetingMapper;
        this.dataPermissionService = dataPermissionService;
        this.meetingJobExecutorService = meetingJobExecutorService;
        this.jobOutboxService = jobOutboxService;
    }

    @Override
    @Transactional
    public List<JobResponse> startPipeline(Long meetingId) {
        dataPermissionService.requireMeetingAccess(meetingId);
        Meeting meeting = requireMeeting(meetingId);
        ensureMeetingProcessing(meeting);

        List<MeetingJob> createdJobs = new ArrayList<>();
        if ("VIDEO".equals(meeting.getSourceType())) {
            createdJobs.add(createOrGetJob(meetingId, BizConstants.JobType.EXTRACT_AUDIO));
        }
        createdJobs.add(createOrGetJob(meetingId, BizConstants.JobType.ASR_TRANSCRIBE));
        createdJobs.add(createOrGetJob(meetingId, BizConstants.JobType.LLM_ANALYSIS));

        for (MeetingJob createdJob : createdJobs) {
            enqueueIfRunnable(createdJob, "pipeline-start");
        }

        return createdJobs.stream().map(this::toResponse).toList();
    }

    @Override
    @Transactional
    public JobResponse retryJob(Long jobId) {
        MeetingJob job = dataPermissionService.requireJobAccess(jobId);
        if (!"FAILED".equals(job.getStatus()) && !"TIMEOUT".equals(job.getStatus())) {
            throw new BusinessException("JOB_RETRY_NOT_ALLOWED", "Only FAILED/TIMEOUT jobs can be retried");
        }

        updateJobStatus(job.getId(), BizConstants.JobStatus.RETRYING, null, null, null, null);
        updateJobStatus(job.getId(), BizConstants.JobStatus.PENDING, null, null, null, null);

        MeetingJob updated = meetingJobMapper.selectById(job.getId());
        enqueueIfRunnable(updated, "manual-retry");
        return toResponse(updated);
    }

    @Override
    @Transactional
    public JobResponse triggerCrmSync(Long meetingId) {
        dataPermissionService.requireMeetingAccess(meetingId);
        MeetingJob job = createOrGetJob(meetingId, BizConstants.JobType.CRM_SYNC);
        enqueueIfRunnable(job, "crm-sync-trigger");
        return toResponse(job);
    }

    @Override
    public DispatchJobsResponse dispatchPendingJobs(int limit) {
        dataPermissionService.assertCanDispatchJobs();
        int requestLimit = limit <= 0 ? 10 : Math.min(limit, 100);
        List<MeetingJob> pickedJobs = meetingJobMapper.selectList(
                new LambdaQueryWrapper<MeetingJob>()
                        .in(MeetingJob::getStatus, BizConstants.JobStatus.PENDING, BizConstants.JobStatus.RETRYING)
                        .orderByAsc(MeetingJob::getId)
                        .last("LIMIT " + requestLimit)
        );

        int succeeded = 0;
        int failed = 0;
        int skipped = 0;
        for (MeetingJob job : pickedJobs) {
            JobExecutionResult result = meetingJobExecutorService.executeJob(job.getId());
            if (result.outcome() == JobExecutionOutcome.SUCCESS) {
                succeeded++;
                continue;
            }
            if (result.outcome() == JobExecutionOutcome.FAILED_RETRY_PENDING
                    || result.outcome() == JobExecutionOutcome.FAILED_TERMINAL) {
                failed++;
                continue;
            }
            skipped++;
        }
        return new DispatchJobsResponse(requestLimit, pickedJobs.size(), succeeded, failed, skipped);
    }

    @Override
    public List<JobResponse> listByMeetingId(Long meetingId) {
        dataPermissionService.requireMeetingAccess(meetingId);
        return meetingJobMapper.selectList(
                        new LambdaQueryWrapper<MeetingJob>()
                                .eq(MeetingJob::getMeetingId, meetingId)
                                .orderByDesc(MeetingJob::getId)
                ).stream()
                .map(this::toResponse)
                .toList();
    }

    private void enqueueIfRunnable(MeetingJob job, String reason) {
        if (job == null || job.getId() == null) {
            return;
        }
        String status = job.getStatus();
        if (Objects.equals(status, BizConstants.JobStatus.PENDING)
                || Objects.equals(status, BizConstants.JobStatus.RETRYING)) {
            jobOutboxService.enqueueExecuteEvent(job.getId(), 0, reason);
        }
    }

    private void ensureMeetingProcessing(Meeting meeting) {
        if (BizConstants.MeetingStatus.DRAFT.equals(meeting.getStatus())
                || BizConstants.MeetingStatus.ANALYSIS_FAILED.equals(meeting.getStatus())) {
            Meeting update = new Meeting();
            update.setId(meeting.getId());
            update.setStatus(BizConstants.MeetingStatus.PROCESSING);
            meetingMapper.updateById(update);
        }
    }

    private MeetingJob createOrGetJob(Long meetingId, String jobType) {
        MeetingJob existing = meetingJobMapper.selectOne(
                new LambdaQueryWrapper<MeetingJob>()
                        .eq(MeetingJob::getMeetingId, meetingId)
                        .eq(MeetingJob::getJobType, jobType)
                        .last("LIMIT 1")
        );
        if (existing != null) {
            return existing;
        }

        MeetingJob create = new MeetingJob();
        create.setMeetingId(meetingId);
        create.setJobType(jobType);
        create.setStatus(BizConstants.JobStatus.PENDING);
        create.setRetryCount(0);
        create.setMaxRetryCount(3);
        create.setRetryable(Boolean.TRUE);
        create.setTimeoutAt(LocalDateTime.now().plusMinutes(10));
        meetingJobMapper.insert(create);
        return meetingJobMapper.selectById(create.getId());
    }

    private void updateJobStatus(
            Long jobId,
            String status,
            String errorCode,
            String errorMessage,
            Integer retryCount,
            Boolean retryable
    ) {
        MeetingJob update = new MeetingJob();
        update.setId(jobId);
        update.setStatus(status);
        if (errorCode != null || Objects.equals(status, BizConstants.JobStatus.SUCCESS)) {
            update.setErrorCode(errorCode);
        }
        if (errorMessage != null || Objects.equals(status, BizConstants.JobStatus.SUCCESS)) {
            update.setErrorMessage(errorMessage);
        }
        if (retryCount != null) {
            update.setRetryCount(retryCount);
        }
        if (retryable != null) {
            update.setRetryable(retryable);
        }
        meetingJobMapper.updateById(update);
    }

    private Meeting requireMeeting(Long meetingId) {
        Meeting meeting = meetingMapper.selectById(meetingId);
        if (meeting == null) {
            throw new BusinessException("MEETING_NOT_FOUND", "Meeting not found: " + meetingId);
        }
        return meeting;
    }

    private JobResponse toResponse(MeetingJob job) {
        return new JobResponse(
                job.getId(),
                job.getMeetingId(),
                job.getJobType(),
                job.getStatus(),
                job.getRetryCount(),
                job.getMaxRetryCount(),
                job.getErrorCode(),
                job.getErrorMessage(),
                job.getRetryable(),
                job.getStartedAt(),
                job.getFinishedAt(),
                job.getCreatedAt(),
                job.getUpdatedAt()
        );
    }
}

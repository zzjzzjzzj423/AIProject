package com.aimeeting.platform.modules.job.service;

import com.aimeeting.platform.modules.job.dto.DispatchJobsResponse;
import com.aimeeting.platform.modules.job.dto.JobResponse;

import java.util.List;

public interface MeetingJobService {

    List<JobResponse> startPipeline(Long meetingId);

    JobResponse retryJob(Long jobId);

    JobResponse triggerCrmSync(Long meetingId);

    DispatchJobsResponse dispatchPendingJobs(int limit);

    List<JobResponse> listByMeetingId(Long meetingId);
}

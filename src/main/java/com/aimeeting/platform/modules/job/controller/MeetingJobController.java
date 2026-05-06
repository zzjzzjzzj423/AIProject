package com.aimeeting.platform.modules.job.controller;

import com.aimeeting.platform.modules.job.dto.DispatchJobsResponse;
import com.aimeeting.platform.modules.job.dto.JobResponse;
import com.aimeeting.platform.modules.job.service.MeetingJobService;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@Validated
@RestController
@RequestMapping("/api/v1")
public class MeetingJobController {

    private final MeetingJobService meetingJobService;

    public MeetingJobController(MeetingJobService meetingJobService) {
        this.meetingJobService = meetingJobService;
    }

    @PostMapping("/meetings/{meetingId}/pipeline/start")
    public List<JobResponse> startPipeline(@PathVariable @NotNull Long meetingId) {
        return meetingJobService.startPipeline(meetingId);
    }

    @PostMapping("/meetings/{meetingId}/crm-sync/trigger")
    public JobResponse triggerCrmSync(@PathVariable @NotNull Long meetingId) {
        return meetingJobService.triggerCrmSync(meetingId);
    }

    @PostMapping("/jobs/{jobId}/retry")
    public JobResponse retryJob(@PathVariable @NotNull Long jobId) {
        return meetingJobService.retryJob(jobId);
    }

    @PostMapping("/jobs/dispatch-once")
    public DispatchJobsResponse dispatchOnce(
            @RequestParam(defaultValue = "10") @Min(1) @Max(100) int limit
    ) {
        return meetingJobService.dispatchPendingJobs(limit);
    }

    @GetMapping("/meetings/{meetingId}/jobs")
    public List<JobResponse> listByMeeting(@PathVariable @NotNull Long meetingId) {
        return meetingJobService.listByMeetingId(meetingId);
    }
}

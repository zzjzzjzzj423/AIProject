package com.aimeeting.platform.modules.job.schedule;

import com.aimeeting.platform.modules.job.service.MeetingJobService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class MeetingJobDispatchScheduler {

    private final MeetingJobService meetingJobService;

    @Value("${job.dispatch.enabled:false}")
    private boolean dispatchEnabled;

    @Value("${job.dispatch.batch-size:10}")
    private int batchSize;

    public MeetingJobDispatchScheduler(MeetingJobService meetingJobService) {
        this.meetingJobService = meetingJobService;
    }

    @Scheduled(fixedDelayString = "${job.dispatch.fixed-delay-ms:5000}")
    public void dispatch() {
        if (!dispatchEnabled) {
            return;
        }
        meetingJobService.dispatchPendingJobs(batchSize);
    }
}

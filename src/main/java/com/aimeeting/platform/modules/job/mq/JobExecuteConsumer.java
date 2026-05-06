package com.aimeeting.platform.modules.job.mq;

import com.aimeeting.platform.modules.job.config.JobQueueProperties;
import com.aimeeting.platform.modules.job.service.JobExecutionOutcome;
import com.aimeeting.platform.modules.job.service.JobExecutionResult;
import com.aimeeting.platform.modules.job.service.JobOutboxService;
import com.aimeeting.platform.modules.job.service.MeetingJobExecutorService;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(prefix = "job.queue", name = "enabled", havingValue = "true", matchIfMissing = true)
public class JobExecuteConsumer {

    private final MeetingJobExecutorService meetingJobExecutorService;
    private final JobOutboxService jobOutboxService;
    private final JobQueueProperties jobQueueProperties;

    public JobExecuteConsumer(
            MeetingJobExecutorService meetingJobExecutorService,
            JobOutboxService jobOutboxService,
            JobQueueProperties jobQueueProperties
    ) {
        this.meetingJobExecutorService = meetingJobExecutorService;
        this.jobOutboxService = jobOutboxService;
        this.jobQueueProperties = jobQueueProperties;
    }

    @RabbitListener(queues = "${job.queue.execute-queue:meeting.job.execute}")
    public void consume(JobQueueMessage message) {
        if (message == null || message.jobId() == null) {
            return;
        }
        JobExecutionResult result = meetingJobExecutorService.executeJob(message.jobId());
        if (result.outcome() == JobExecutionOutcome.SKIPPED_NOT_READY) {
            jobOutboxService.enqueueExecuteEvent(
                    result.jobId(),
                    jobQueueProperties.getNotReadyDelaySeconds(),
                    "dependency-not-ready"
            );
            return;
        }
        if (result.outcome() == JobExecutionOutcome.FAILED_RETRY_PENDING) {
            int delay = computeRetryDelaySeconds(result.retryCount());
            jobOutboxService.enqueueExecuteEvent(result.jobId(), delay, "job-retry");
            return;
        }
        if (result.outcome() == JobExecutionOutcome.FAILED_TERMINAL) {
            jobOutboxService.enqueueDlqEvent(result.jobId(), result.retryCount(), result.reason());
        }
    }

    private int computeRetryDelaySeconds(Integer retryCount) {
        int safeRetryCount = retryCount == null ? 1 : Math.max(retryCount, 1);
        long baseDelay = Math.max(jobQueueProperties.getRetryBaseDelaySeconds(), 1);
        long factor = 1L << Math.min(safeRetryCount - 1, 5);
        long delay = baseDelay * factor;
        return (int) Math.min(delay, 300);
    }
}

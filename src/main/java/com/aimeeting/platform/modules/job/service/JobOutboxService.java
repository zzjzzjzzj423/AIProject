package com.aimeeting.platform.modules.job.service;

import com.aimeeting.platform.modules.job.entity.JobOutboxEvent;

import java.util.List;

public interface JobOutboxService {

    void enqueueExecuteEvent(Long jobId, int delaySeconds, String reason);

    void enqueueDlqEvent(Long jobId, Integer retryCount, String reason);

    List<JobOutboxEvent> pickDueEvents(int limit);

    void markSent(JobOutboxEvent event);

    void markPublishFailed(JobOutboxEvent event, String errorMessage);
}

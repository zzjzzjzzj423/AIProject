package com.aimeeting.platform.modules.job.service.impl;

import com.aimeeting.platform.common.BizConstants;
import com.aimeeting.platform.modules.job.config.JobQueueProperties;
import com.aimeeting.platform.modules.job.entity.JobOutboxEvent;
import com.aimeeting.platform.modules.job.mapper.JobOutboxEventMapper;
import com.aimeeting.platform.modules.job.mq.JobQueueMessage;
import com.aimeeting.platform.modules.job.service.JobOutboxService;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.List;

@Service
public class JobOutboxServiceImpl implements JobOutboxService {

    private final JobOutboxEventMapper jobOutboxEventMapper;
    private final ObjectMapper objectMapper;
    private final JobQueueProperties jobQueueProperties;

    public JobOutboxServiceImpl(
            JobOutboxEventMapper jobOutboxEventMapper,
            ObjectMapper objectMapper,
            JobQueueProperties jobQueueProperties
    ) {
        this.jobOutboxEventMapper = jobOutboxEventMapper;
        this.objectMapper = objectMapper;
        this.jobQueueProperties = jobQueueProperties;
    }

    @Override
    public void enqueueExecuteEvent(Long jobId, int delaySeconds, String reason) {
        insertEvent(jobId, BizConstants.OutboxEventType.JOB_EXECUTE, 0, delaySeconds, reason);
    }

    @Override
    public void enqueueDlqEvent(Long jobId, Integer retryCount, String reason) {
        int safeRetryCount = retryCount == null ? 0 : retryCount;
        insertEvent(jobId, BizConstants.OutboxEventType.JOB_DLQ, safeRetryCount, 0, reason);
    }

    @Override
    public List<JobOutboxEvent> pickDueEvents(int limit) {
        int requestLimit = limit <= 0 ? 50 : Math.min(limit, 500);
        return jobOutboxEventMapper.selectList(
                new LambdaQueryWrapper<JobOutboxEvent>()
                        .eq(JobOutboxEvent::getStatus, BizConstants.OutboxStatus.NEW)
                        .le(JobOutboxEvent::getNextRetryAt, LocalDateTime.now())
                        .orderByAsc(JobOutboxEvent::getId)
                        .last("LIMIT " + requestLimit)
        );
    }

    @Override
    public void markSent(JobOutboxEvent event) {
        JobOutboxEvent update = new JobOutboxEvent();
        update.setId(event.getId());
        update.setStatus(BizConstants.OutboxStatus.SENT);
        update.setSentAt(LocalDateTime.now());
        update.setErrorMessage(null);
        jobOutboxEventMapper.updateById(update);
    }

    @Override
    public void markPublishFailed(JobOutboxEvent event, String errorMessage) {
        int currentRetry = event.getRetryCount() == null ? 0 : event.getRetryCount();
        int nextRetry = currentRetry + 1;
        JobOutboxEvent update = new JobOutboxEvent();
        update.setId(event.getId());
        update.setRetryCount(nextRetry);
        update.setErrorMessage(trimError(errorMessage));
        if (nextRetry >= jobQueueProperties.getPublisherMaxRetryCount()) {
            update.setStatus(BizConstants.OutboxStatus.FAILED);
        } else {
            update.setStatus(BizConstants.OutboxStatus.NEW);
            update.setNextRetryAt(LocalDateTime.now().plusSeconds(jobQueueProperties.getPublisherRetryDelaySeconds()));
        }
        jobOutboxEventMapper.updateById(update);
    }

    private void insertEvent(Long jobId, String eventType, int retryCount, int delaySeconds, String reason) {
        JobQueueMessage message = new JobQueueMessage(
                jobId,
                eventType,
                retryCount,
                reason,
                LocalDateTime.now()
        );
        JobOutboxEvent event = new JobOutboxEvent();
        event.setJobId(jobId);
        event.setEventType(eventType);
        event.setPayload(serializePayload(message));
        event.setStatus(BizConstants.OutboxStatus.NEW);
        event.setRetryCount(0);
        event.setNextRetryAt(LocalDateTime.now().plusSeconds(Math.max(delaySeconds, 0)));
        jobOutboxEventMapper.insert(event);
    }

    private String serializePayload(JobQueueMessage payload) {
        try {
            return objectMapper.writeValueAsString(payload);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Failed to serialize outbox payload", ex);
        }
    }

    private String trimError(String errorMessage) {
        if (errorMessage == null) {
            return null;
        }
        return errorMessage.length() <= 4000 ? errorMessage : errorMessage.substring(0, 4000);
    }
}

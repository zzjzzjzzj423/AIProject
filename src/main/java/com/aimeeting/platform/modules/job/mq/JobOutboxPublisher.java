package com.aimeeting.platform.modules.job.mq;

import com.aimeeting.platform.common.BizConstants;
import com.aimeeting.platform.modules.job.config.JobQueueProperties;
import com.aimeeting.platform.modules.job.entity.JobOutboxEvent;
import com.aimeeting.platform.modules.job.service.JobOutboxService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
public class JobOutboxPublisher {

    private final JobOutboxService jobOutboxService;
    private final JobQueueProperties jobQueueProperties;
    private final RabbitTemplate rabbitTemplate;
    private final ObjectMapper objectMapper;

    public JobOutboxPublisher(
            JobOutboxService jobOutboxService,
            JobQueueProperties jobQueueProperties,
            RabbitTemplate rabbitTemplate,
            ObjectMapper objectMapper
    ) {
        this.jobOutboxService = jobOutboxService;
        this.jobQueueProperties = jobQueueProperties;
        this.rabbitTemplate = rabbitTemplate;
        this.objectMapper = objectMapper;
    }

    @Scheduled(fixedDelayString = "${job.queue.publisher-fixed-delay-ms:1000}")
    public void publishDueEvents() {
        if (!jobQueueProperties.isEnabled()) {
            return;
        }
        List<JobOutboxEvent> events = jobOutboxService.pickDueEvents(jobQueueProperties.getPublisherBatchSize());
        for (JobOutboxEvent event : events) {
            try {
                JobQueueMessage payload = objectMapper.readValue(event.getPayload(), JobQueueMessage.class);
                publish(event.getEventType(), payload);
                jobOutboxService.markSent(event);
            } catch (Exception ex) {
                jobOutboxService.markPublishFailed(event, ex.getMessage());
            }
        }
    }

    private void publish(String eventType, JobQueueMessage payload) {
        if (BizConstants.OutboxEventType.JOB_DLQ.equals(eventType)) {
            rabbitTemplate.convertAndSend(
                    jobQueueProperties.getDlqExchange(),
                    jobQueueProperties.getDlqRoutingKey(),
                    payload
            );
            return;
        }
        rabbitTemplate.convertAndSend(
                jobQueueProperties.getExecuteExchange(),
                jobQueueProperties.getExecuteRoutingKey(),
                payload
        );
    }
}

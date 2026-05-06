package com.aimeeting.platform.modules.job.mq;

import java.time.LocalDateTime;

public record JobQueueMessage(
        Long jobId,
        String eventType,
        Integer retryCount,
        String reason,
        LocalDateTime createdAt
) {
}

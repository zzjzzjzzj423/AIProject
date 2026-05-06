package com.aimeeting.platform.modules.job.dto;

import java.time.LocalDateTime;

public record JobResponse(
        Long id,
        Long meetingId,
        String jobType,
        String status,
        Integer retryCount,
        Integer maxRetryCount,
        String errorCode,
        String errorMessage,
        Boolean retryable,
        LocalDateTime startedAt,
        LocalDateTime finishedAt,
        LocalDateTime createdAt,
        LocalDateTime updatedAt
) {
}

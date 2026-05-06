package com.aimeeting.platform.modules.job.service;

public record JobExecutionResult(
        Long jobId,
        JobExecutionOutcome outcome,
        Integer retryCount,
        String reason
) {
}

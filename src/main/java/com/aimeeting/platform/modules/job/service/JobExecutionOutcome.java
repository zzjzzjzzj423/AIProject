package com.aimeeting.platform.modules.job.service;

public enum JobExecutionOutcome {
    SUCCESS,
    FAILED_RETRY_PENDING,
    FAILED_TERMINAL,
    SKIPPED_NOT_READY,
    SKIPPED_NOT_EXECUTABLE
}

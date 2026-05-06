package com.aimeeting.platform.modules.job.dto;

public record DispatchJobsResponse(
        int requested,
        int picked,
        int succeeded,
        int failed,
        int skipped
) {
}

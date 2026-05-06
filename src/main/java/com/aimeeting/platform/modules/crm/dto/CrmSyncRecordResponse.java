package com.aimeeting.platform.modules.crm.dto;

import java.time.LocalDateTime;

public record CrmSyncRecordResponse(
        Long id,
        Long meetingId,
        Long analysisId,
        String crmType,
        String syncStatus,
        Integer retryCount,
        Integer maxRetryCount,
        String targetCustomerId,
        String targetOpportunityId,
        String errorCode,
        String errorMessage,
        Boolean retryable,
        LocalDateTime lastSyncAt,
        LocalDateTime createdAt,
        LocalDateTime updatedAt
) {
}

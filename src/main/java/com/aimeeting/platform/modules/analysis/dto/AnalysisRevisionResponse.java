package com.aimeeting.platform.modules.analysis.dto;

import java.time.LocalDateTime;

public record AnalysisRevisionResponse(
        Long id,
        Long analysisId,
        Long meetingId,
        String revisedSummary,
        String revisedActionItems,
        String revisedIntentionLevel,
        String revisedRiskTags,
        Long revisedBy,
        String revisionReason,
        LocalDateTime createdAt
) {
}

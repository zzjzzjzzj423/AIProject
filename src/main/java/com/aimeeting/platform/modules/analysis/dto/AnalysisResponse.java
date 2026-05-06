package com.aimeeting.platform.modules.analysis.dto;

import java.time.LocalDateTime;
import java.util.List;

public record AnalysisResponse(
        Long id,
        Long meetingId,
        Long transcriptId,
        String summary,
        String customerNeeds,
        String actionItems,
        String intentionLevel,
        String riskTags,
        String suggestions,
        String rawOutput,
        String schemaVersion,
        String status,
        LocalDateTime createdAt,
        List<AnalysisEvidenceResponse> evidence
) {
}

package com.aimeeting.platform.modules.analysis.dto;

public record AnalysisEvidenceResponse(
        Long id,
        String fieldName,
        String evidenceText,
        Long transcriptSegmentId,
        Integer startTimeMs,
        Integer endTimeMs
) {
}

package com.aimeeting.platform.modules.analysis.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record CreateAnalysisRevisionRequest(
        @Size(max = 2000) String revisedSummary,
        String revisedActionItems,
        @Pattern(regexp = "HIGH|MEDIUM|LOW") String revisedIntentionLevel,
        String revisedRiskTags,
        @NotNull Long revisedBy,
        @Size(max = 255) String revisionReason
) {
}

package com.aimeeting.platform.web.dto;

import jakarta.validation.constraints.Size;

public record LlmAnalyzeRequest(
        @Size(max = 4000) String systemPrompt,
        @Size(max = 4000) String userPrompt,
        String transcriptText,
        @Size(max = 32) String schemaVersion
) {
}

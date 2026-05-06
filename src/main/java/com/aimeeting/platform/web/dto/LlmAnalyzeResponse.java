package com.aimeeting.platform.web.dto;

import com.fasterxml.jackson.databind.JsonNode;

public record LlmAnalyzeResponse(
        String provider,
        String modelId,
        String schemaVersion,
        JsonNode structuredJson,
        String rawOutput,
        Integer promptTokens,
        Integer completionTokens,
        Integer totalTokens
) {
}

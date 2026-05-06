package com.aimeeting.platform.ai.domain;

import com.fasterxml.jackson.databind.JsonNode;

public record LlmResult(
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

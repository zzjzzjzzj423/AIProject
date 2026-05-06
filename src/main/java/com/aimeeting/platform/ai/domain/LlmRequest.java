package com.aimeeting.platform.ai.domain;

public record LlmRequest(
        String systemPrompt,
        String userPrompt,
        String transcriptText,
        String schemaVersion
) {
}

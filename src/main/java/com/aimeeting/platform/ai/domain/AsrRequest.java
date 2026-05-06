package com.aimeeting.platform.ai.domain;

public record AsrRequest(
        String fileUrl,
        String language,
        String mimeType
) {
}

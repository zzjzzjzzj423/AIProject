package com.aimeeting.platform.modules.file.dto;

import java.time.Instant;

public record FileDownloadUrlResponse(
        String downloadUrl,
        Instant expiresAt
) {
}

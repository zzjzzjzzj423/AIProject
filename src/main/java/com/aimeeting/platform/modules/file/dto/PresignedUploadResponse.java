package com.aimeeting.platform.modules.file.dto;

import java.time.Instant;
import java.util.Map;

public record PresignedUploadResponse(
        Boolean alreadyExists,
        MeetingFileResponse existingFile,
        String uploadUrl,
        String fileUrl,
        String objectKey,
        String method,
        Instant expiresAt,
        Map<String, String> requiredHeaders
) {
}

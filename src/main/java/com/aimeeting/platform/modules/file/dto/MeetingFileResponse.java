package com.aimeeting.platform.modules.file.dto;

import java.time.LocalDateTime;

public record MeetingFileResponse(
        Long id,
        Long meetingId,
        String fileType,
        String fileName,
        String fileUrl,
        Long fileSize,
        String mimeType,
        Integer durationSeconds,
        String fileHash,
        Long uploadedBy,
        String uploadStatus,
        LocalDateTime createdAt
) {
}

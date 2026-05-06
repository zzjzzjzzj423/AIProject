package com.aimeeting.platform.modules.meeting.dto;

import java.time.LocalDateTime;

public record MeetingResponse(
        Long id,
        String meetingNo,
        String title,
        String customerName,
        Long salesUserId,
        LocalDateTime meetingTime,
        String sourceType,
        String status,
        String analysisStatus,
        String crmSyncStatus,
        String intentionLevel,
        Boolean archived,
        Long createdBy,
        LocalDateTime createdAt,
        LocalDateTime updatedAt
) {
}

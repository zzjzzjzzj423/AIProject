package com.aimeeting.platform.modules.transcript.dto;

import java.time.LocalDateTime;
import java.util.List;

public record TranscriptResponse(
        Long id,
        Long meetingId,
        String provider,
        String fullText,
        String language,
        Integer durationSeconds,
        Integer wordCount,
        String status,
        LocalDateTime createdAt,
        List<TranscriptSegmentResponse> segments
) {
}

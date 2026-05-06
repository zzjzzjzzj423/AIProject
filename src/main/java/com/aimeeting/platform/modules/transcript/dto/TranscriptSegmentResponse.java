package com.aimeeting.platform.modules.transcript.dto;

public record TranscriptSegmentResponse(
        Long id,
        Integer segmentIndex,
        Integer startTimeMs,
        Integer endTimeMs,
        String text
) {
}

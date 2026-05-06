package com.aimeeting.platform.ai.domain;

import java.util.List;

public record AsrResult(
        String provider,
        String fullText,
        String language,
        Integer durationSeconds,
        List<Segment> segments,
        String rawPayload
) {

    public record Segment(
            int segmentIndex,
            int startTimeMs,
            int endTimeMs,
            String text
    ) {
    }
}

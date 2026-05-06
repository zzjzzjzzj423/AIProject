package com.aimeeting.platform.modules.meeting.dto;

import java.util.List;

public record MeetingPageResponse(
        long page,
        long size,
        long total,
        List<MeetingResponse> records
) {
}

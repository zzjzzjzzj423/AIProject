package com.aimeeting.platform.modules.transcript.service;

import com.aimeeting.platform.modules.transcript.dto.TranscriptResponse;

public interface TranscriptService {

    TranscriptResponse getByMeetingId(Long meetingId);
}

package com.aimeeting.platform.modules.meeting.service;

import com.aimeeting.platform.modules.meeting.dto.CreateMeetingRequest;
import com.aimeeting.platform.modules.meeting.dto.MeetingPageResponse;
import com.aimeeting.platform.modules.meeting.dto.MeetingResponse;

public interface MeetingService {

    MeetingResponse createMeeting(CreateMeetingRequest request);

    MeetingResponse getMeetingById(Long meetingId);

    MeetingPageResponse pageMeetings(int page, int size);
}

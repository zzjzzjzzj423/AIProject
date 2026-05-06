package com.aimeeting.platform.modules.meeting.controller;

import com.aimeeting.platform.modules.meeting.dto.CreateMeetingRequest;
import com.aimeeting.platform.modules.meeting.dto.MeetingPageResponse;
import com.aimeeting.platform.modules.meeting.dto.MeetingResponse;
import com.aimeeting.platform.modules.meeting.service.MeetingService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@Validated
@RestController
@RequestMapping("/api/v1/meetings")
public class MeetingController {

    private final MeetingService meetingService;

    public MeetingController(MeetingService meetingService) {
        this.meetingService = meetingService;
    }

    @PostMapping
    public MeetingResponse createMeeting(@Valid @RequestBody CreateMeetingRequest request) {
        return meetingService.createMeeting(request);
    }

    @GetMapping("/{meetingId}")
    public MeetingResponse getMeeting(@PathVariable @NotNull Long meetingId) {
        return meetingService.getMeetingById(meetingId);
    }

    @GetMapping
    public MeetingPageResponse pageMeetings(
            @RequestParam(defaultValue = "1") @Min(1) int page,
            @RequestParam(defaultValue = "10") @Min(1) @Max(100) int size
    ) {
        return meetingService.pageMeetings(page, size);
    }
}

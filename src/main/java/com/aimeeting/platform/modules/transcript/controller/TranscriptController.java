package com.aimeeting.platform.modules.transcript.controller;

import com.aimeeting.platform.modules.transcript.dto.TranscriptResponse;
import com.aimeeting.platform.modules.transcript.service.TranscriptService;
import jakarta.validation.constraints.NotNull;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Validated
@RestController
@RequestMapping("/api/v1/meetings/{meetingId}/transcript")
public class TranscriptController {

    private final TranscriptService transcriptService;

    public TranscriptController(TranscriptService transcriptService) {
        this.transcriptService = transcriptService;
    }

    @GetMapping
    public TranscriptResponse getByMeeting(@PathVariable @NotNull Long meetingId) {
        return transcriptService.getByMeetingId(meetingId);
    }
}

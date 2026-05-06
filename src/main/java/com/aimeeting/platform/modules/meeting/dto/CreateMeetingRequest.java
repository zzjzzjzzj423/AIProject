package com.aimeeting.platform.modules.meeting.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.LocalDateTime;

public record CreateMeetingRequest(
        @NotBlank @Size(max = 255) String title,
        @NotBlank @Size(max = 255) String customerName,
        @NotNull Long salesUserId,
        @NotNull LocalDateTime meetingTime,
        @NotBlank @Pattern(regexp = "AUDIO|VIDEO") String sourceType,
        @NotNull Long createdBy
) {
}

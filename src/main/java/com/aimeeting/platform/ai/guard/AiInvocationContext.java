package com.aimeeting.platform.ai.guard;

public record AiInvocationContext(
        Long userId,
        Long meetingId,
        String jobType
) {
}

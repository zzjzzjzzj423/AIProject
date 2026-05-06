package com.aimeeting.platform.ai.guard;

public record RateLimitDecision(
        boolean allowed,
        long retryAfterMillis
) {

    public static RateLimitDecision allow() {
        return new RateLimitDecision(true, 0);
    }

    public static RateLimitDecision deny(long retryAfterMillis) {
        return new RateLimitDecision(false, Math.max(0, retryAfterMillis));
    }
}

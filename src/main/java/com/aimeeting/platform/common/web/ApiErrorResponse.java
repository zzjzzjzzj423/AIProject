package com.aimeeting.platform.common.web;

public record ApiErrorResponse(
        String errorCode,
        String message,
        Boolean retryable
) {
}

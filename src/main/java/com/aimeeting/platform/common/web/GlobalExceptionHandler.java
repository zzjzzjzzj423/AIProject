package com.aimeeting.platform.common.web;

import com.aimeeting.platform.common.exception.AiProviderException;
import com.aimeeting.platform.common.exception.BusinessException;
import com.aimeeting.platform.common.exception.ForbiddenException;
import com.aimeeting.platform.common.exception.UnauthorizedException;
import io.jsonwebtoken.JwtException;
import jakarta.validation.ConstraintViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice
public class GlobalExceptionHandler {

    @ExceptionHandler(BusinessException.class)
    public ResponseEntity<ApiErrorResponse> handleBusinessException(BusinessException ex) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(new ApiErrorResponse(ex.getErrorCode(), ex.getMessage(), null));
    }

    @ExceptionHandler(UnauthorizedException.class)
    public ResponseEntity<ApiErrorResponse> handleUnauthorizedException(UnauthorizedException ex) {
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                .body(new ApiErrorResponse(ex.getErrorCode(), ex.getMessage(), null));
    }

    @ExceptionHandler(ForbiddenException.class)
    public ResponseEntity<ApiErrorResponse> handleForbiddenException(ForbiddenException ex) {
        return ResponseEntity.status(HttpStatus.FORBIDDEN)
                .body(new ApiErrorResponse(ex.getErrorCode(), ex.getMessage(), null));
    }

    @ExceptionHandler(AiProviderException.class)
    public ResponseEntity<ApiErrorResponse> handleAiProviderException(AiProviderException ex) {
        HttpStatus status = HttpStatus.BAD_GATEWAY;
        String errorCode = ex.getErrorCode();
        if (errorCode != null && errorCode.startsWith("AI_GUARD_RATE_LIMITED")) {
            status = HttpStatus.TOO_MANY_REQUESTS;
        } else if ("AI_GUARD_INFLIGHT_DUPLICATE".equals(errorCode)
                || "AI_GUARD_DAILY_BUDGET_EXCEEDED".equals(errorCode)) {
            status = HttpStatus.TOO_MANY_REQUESTS;
        } else if ("AI_GUARD_CIRCUIT_OPEN".equals(errorCode)) {
            status = HttpStatus.SERVICE_UNAVAILABLE;
        }
        return ResponseEntity.status(status)
                .body(new ApiErrorResponse(errorCode, ex.getMessage(), ex.isRetryable()));
    }

    @ExceptionHandler({MethodArgumentNotValidException.class, ConstraintViolationException.class})
    public ResponseEntity<ApiErrorResponse> handleValidationException(Exception ex) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(new ApiErrorResponse("REQUEST_VALIDATION_FAILED", ex.getMessage(), null));
    }

    @ExceptionHandler(JwtException.class)
    public ResponseEntity<ApiErrorResponse> handleJwtException(JwtException ex) {
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                .body(new ApiErrorResponse("TOKEN_INVALID", ex.getMessage(), null));
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiErrorResponse> handleUnhandledException(Exception ex) {
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(new ApiErrorResponse("INTERNAL_SERVER_ERROR", ex.getMessage(), null));
    }
}

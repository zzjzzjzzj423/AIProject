package com.aimeeting.platform.modules.auth.dto;

public record UserProfileResponse(
        Long userId,
        String username,
        String realName,
        String role,
        String status
) {
}

package com.aimeeting.platform.modules.auth.dto;

public record AuthResponse(
        Long userId,
        String username,
        String realName,
        String role,
        String token
) {
}

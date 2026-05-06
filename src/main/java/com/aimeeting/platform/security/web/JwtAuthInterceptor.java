package com.aimeeting.platform.security.web;

import com.aimeeting.platform.common.exception.ForbiddenException;
import com.aimeeting.platform.common.exception.UnauthorizedException;
import com.aimeeting.platform.modules.user.entity.UserAccount;
import com.aimeeting.platform.modules.user.mapper.UserAccountMapper;
import com.aimeeting.platform.security.context.CurrentRequestUser;
import com.aimeeting.platform.security.context.RequestUserContextHolder;
import com.aimeeting.platform.security.service.JwtService;
import io.jsonwebtoken.Claims;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.servlet.HandlerInterceptor;

@Component
public class JwtAuthInterceptor implements HandlerInterceptor {

    private final JwtService jwtService;
    private final UserAccountMapper userAccountMapper;

    public JwtAuthInterceptor(JwtService jwtService, UserAccountMapper userAccountMapper) {
        this.jwtService = jwtService;
        this.userAccountMapper = userAccountMapper;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        RequestUserContextHolder.clear();

        String authorization = request.getHeader(HttpHeaders.AUTHORIZATION);
        if (!StringUtils.hasText(authorization) || !authorization.startsWith("Bearer ")) {
            throw new UnauthorizedException("TOKEN_MISSING", "Authorization header must be 'Bearer <token>'");
        }

        String token = authorization.substring("Bearer ".length()).trim();
        if (!StringUtils.hasText(token)) {
            throw new UnauthorizedException("TOKEN_MISSING", "Authorization header must be 'Bearer <token>'");
        }

        Claims claims = jwtService.parseToken(token);
        Long userId = parseUserId(claims.getSubject());
        UserAccount user = userAccountMapper.selectById(userId);
        if (user == null) {
            throw new UnauthorizedException("USER_NOT_FOUND", "User not found");
        }
        if (!"ENABLED".equals(user.getStatus())) {
            throw new ForbiddenException("USER_DISABLED", "User is disabled");
        }

        RequestUserContextHolder.set(new CurrentRequestUser(
                user.getId(),
                user.getUsername(),
                normalizeRole(user.getRole())
        ));
        return true;
    }

    @Override
    public void afterCompletion(
            HttpServletRequest request,
            HttpServletResponse response,
            Object handler,
            Exception ex
    ) {
        RequestUserContextHolder.clear();
    }

    private Long parseUserId(String subject) {
        try {
            return Long.parseLong(subject);
        } catch (Exception ex) {
            throw new UnauthorizedException("TOKEN_INVALID", "Invalid token subject");
        }
    }

    private String normalizeRole(String role) {
        return role == null ? "" : role.trim().toUpperCase();
    }
}

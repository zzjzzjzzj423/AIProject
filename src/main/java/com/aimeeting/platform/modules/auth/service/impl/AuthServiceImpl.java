package com.aimeeting.platform.modules.auth.service.impl;

import com.aimeeting.platform.common.exception.BusinessException;
import com.aimeeting.platform.modules.auth.dto.AuthResponse;
import com.aimeeting.platform.modules.auth.dto.LoginRequest;
import com.aimeeting.platform.modules.auth.dto.RegisterRequest;
import com.aimeeting.platform.modules.auth.dto.UserProfileResponse;
import com.aimeeting.platform.modules.auth.service.AuthService;
import com.aimeeting.platform.modules.user.entity.UserAccount;
import com.aimeeting.platform.modules.user.mapper.UserAccountMapper;
import com.aimeeting.platform.security.service.JwtService;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import io.jsonwebtoken.Claims;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

@Service
public class AuthServiceImpl implements AuthService {

    private final UserAccountMapper userAccountMapper;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;

    public AuthServiceImpl(
            UserAccountMapper userAccountMapper,
            PasswordEncoder passwordEncoder,
            JwtService jwtService
    ) {
        this.userAccountMapper = userAccountMapper;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
    }

    @Override
    public AuthResponse register(RegisterRequest request) {
        String username = request.username().trim();
        UserAccount existing = userAccountMapper.selectOne(
                new LambdaQueryWrapper<UserAccount>()
                        .eq(UserAccount::getUsername, username)
                        .last("LIMIT 1")
        );
        if (existing != null) {
            throw new BusinessException("USERNAME_ALREADY_EXISTS", "Username already exists");
        }

        UserAccount entity = new UserAccount();
        entity.setUsername(username);
        entity.setPasswordHash(passwordEncoder.encode(request.password()));
        entity.setRealName(request.realName().trim());
        entity.setRole(StringUtils.hasText(request.role()) ? request.role() : "SALES");
        entity.setStatus("ENABLED");
        userAccountMapper.insert(entity);

        UserAccount created = userAccountMapper.selectById(entity.getId());
        return buildAuthResponse(created);
    }

    @Override
    public AuthResponse login(LoginRequest request) {
        UserAccount user = userAccountMapper.selectOne(
                new LambdaQueryWrapper<UserAccount>()
                        .eq(UserAccount::getUsername, request.username().trim())
                        .last("LIMIT 1")
        );
        if (user == null || !passwordEncoder.matches(request.password(), user.getPasswordHash())) {
            throw new BusinessException("INVALID_CREDENTIALS", "Username or password is incorrect");
        }
        if (!"ENABLED".equals(user.getStatus())) {
            throw new BusinessException("USER_DISABLED", "User is disabled");
        }
        return buildAuthResponse(user);
    }

    @Override
    public UserProfileResponse profile(String bearerToken) {
        String token = extractToken(bearerToken);
        Claims claims = jwtService.parseToken(token);
        Long userId = Long.parseLong(claims.getSubject());
        UserAccount user = userAccountMapper.selectById(userId);
        if (user == null) {
            throw new BusinessException("USER_NOT_FOUND", "User not found");
        }
        return new UserProfileResponse(
                user.getId(),
                user.getUsername(),
                user.getRealName(),
                user.getRole(),
                user.getStatus()
        );
    }

    private AuthResponse buildAuthResponse(UserAccount user) {
        String token = jwtService.generateToken(user);
        return new AuthResponse(
                user.getId(),
                user.getUsername(),
                user.getRealName(),
                user.getRole(),
                token
        );
    }

    private String extractToken(String bearerToken) {
        if (!StringUtils.hasText(bearerToken) || !bearerToken.startsWith("Bearer ")) {
            throw new BusinessException("TOKEN_MISSING", "Authorization header must be 'Bearer <token>'");
        }
        return bearerToken.substring("Bearer ".length()).trim();
    }
}

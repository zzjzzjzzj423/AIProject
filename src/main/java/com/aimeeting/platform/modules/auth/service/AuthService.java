package com.aimeeting.platform.modules.auth.service;

import com.aimeeting.platform.modules.auth.dto.AuthResponse;
import com.aimeeting.platform.modules.auth.dto.LoginRequest;
import com.aimeeting.platform.modules.auth.dto.RegisterRequest;
import com.aimeeting.platform.modules.auth.dto.UserProfileResponse;

public interface AuthService {

    AuthResponse register(RegisterRequest request);

    AuthResponse login(LoginRequest request);

    UserProfileResponse profile(String bearerToken);
}

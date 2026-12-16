package com.joychen.getittutor.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.joychen.getittutor.common.BusinessException;
import com.joychen.getittutor.dto.AuthResponse;
import com.joychen.getittutor.dto.LoginRequest;
import com.joychen.getittutor.dto.RegisterRequest;
import com.joychen.getittutor.dto.UserInfoResponse;
import com.joychen.getittutor.entity.TutorProfile;
import com.joychen.getittutor.entity.TutorUser;
import com.joychen.getittutor.mapper.TutorProfileMapper;
import com.joychen.getittutor.mapper.TutorUserMapper;
import com.joychen.getittutor.security.JwtUtil;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import java.time.OffsetDateTime;

@Service
@RequiredArgsConstructor
public class AuthService {

    private static final String INVALID_CREDENTIALS_MESSAGE = "用户名或密码错误";

    private final TutorUserMapper tutorUserMapper;
    private final TutorProfileMapper tutorProfileMapper;
    private final PasswordEncoder passwordEncoder;
    private final JwtUtil jwtUtil;

    public AuthResponse register(RegisterRequest request) {
        String username = request.getUsername().trim();
        if (username.length() < 3 || username.length() > 32) {
            throw BusinessException.badRequest("用户名长度须在 3 到 32 个字符之间");
        }

        TutorUser existing = findByUsername(username);
        if (existing != null) {
            throw BusinessException.conflict("用户名已被占用");
        }

        TutorUser user = TutorUser.builder()
                .username(username)
                .passwordHash(passwordEncoder.encode(request.getPassword()))
                .isGuest(false)
                .expiresAt(null)
                .createdAt(OffsetDateTime.now())
                .build();

        try {
            tutorUserMapper.insert(user);
        } catch (DuplicateKeyException ex) {
            throw BusinessException.conflict("用户名已被占用");
        }

        String token = jwtUtil.generateToken(user);
        return AuthResponse.builder()
                .token(token)
                .user(toUserInfo(user, false))
                .build();
    }

    public AuthResponse login(LoginRequest request) {
        String username = request.getUsername().trim();
        TutorUser user = findByUsername(username);
        if (user == null || !passwordEncoder.matches(request.getPassword(), user.getPasswordHash())) {
            throw BusinessException.unauthorized(INVALID_CREDENTIALS_MESSAGE);
        }

        if (Boolean.TRUE.equals(user.getIsGuest())
                && user.getExpiresAt() != null
                && user.getExpiresAt().isBefore(OffsetDateTime.now())) {
            throw BusinessException.unauthorized(INVALID_CREDENTIALS_MESSAGE);
        }

        String token = jwtUtil.generateToken(user);
        boolean profileInitialized = isProfileInitialized(user.getId());
        return AuthResponse.builder()
                .token(token)
                .user(toUserInfo(user, profileInitialized))
                .build();
    }

    public UserInfoResponse getCurrentUser(Long userId) {
        TutorUser user = tutorUserMapper.selectById(userId);
        if (user == null) {
            throw BusinessException.unauthorized("用户不存在或已失效");
        }
        boolean profileInitialized = isProfileInitialized(user.getId());
        return toUserInfo(user, profileInitialized);
    }

    public boolean isProfileInitialized(Long userId) {
        TutorProfile profile = tutorProfileMapper.selectById(userId);
        return profile != null && Boolean.TRUE.equals(profile.getInitialized());
    }

    public UserInfoResponse toUserInfo(TutorUser user, boolean profileInitialized) {
        return UserInfoResponse.builder()
                .id(user.getId())
                .username(user.getUsername())
                .isGuest(Boolean.TRUE.equals(user.getIsGuest()))
                .profileInitialized(profileInitialized)
                .expiresAt(user.getExpiresAt())
                .build();
    }

    private TutorUser findByUsername(String username) {
        return tutorUserMapper.selectOne(new LambdaQueryWrapper<TutorUser>()
                .eq(TutorUser::getUsername, username));
    }
}

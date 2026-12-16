package com.joychen.getittutor.service;

import com.joychen.getittutor.dto.AuthResponse;
import com.joychen.getittutor.entity.TutorKnowledgePoint;
import com.joychen.getittutor.entity.TutorProfile;
import com.joychen.getittutor.entity.TutorReviewCard;
import com.joychen.getittutor.entity.TutorUser;
import com.joychen.getittutor.mapper.TutorKnowledgePointMapper;
import com.joychen.getittutor.mapper.TutorProfileMapper;
import com.joychen.getittutor.mapper.TutorReviewCardMapper;
import com.joychen.getittutor.mapper.TutorUserMapper;
import com.joychen.getittutor.security.JwtUtil;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class GuestExperienceService {

    private static final String ALPHANUM = "abcdefghijklmnopqrstuvwxyz0123456789";
    private static final int RANDOM_ID_LENGTH = 8;
    private static final int MAX_USERNAME_RETRIES = 5;

    private final SecureRandom secureRandom = new SecureRandom();

    private final GuestProperties guestProperties;
    private final GuestRateLimiter guestRateLimiter;
    private final GuestSeedDataFactory guestSeedDataFactory;
    private final TutorUserMapper tutorUserMapper;
    private final TutorProfileMapper tutorProfileMapper;
    private final TutorKnowledgePointMapper tutorKnowledgePointMapper;
    private final TutorReviewCardMapper tutorReviewCardMapper;
    private final PasswordEncoder passwordEncoder;
    private final JwtUtil jwtUtil;
    private final AuthService authService;

    @Transactional
    public AuthResponse createGuest(String clientIp) {
        guestRateLimiter.checkAndConsume(clientIp);

        OffsetDateTime now = OffsetDateTime.now();
        OffsetDateTime expiresAt = now.plusHours(guestProperties.getTtlHours());
        TutorUser guestUser = insertUniqueGuestUser(now, expiresAt);

        TutorProfile seedProfile = guestSeedDataFactory.buildSeedProfile(guestUser.getId());
        tutorProfileMapper.insert(seedProfile);

        List<TutorKnowledgePoint> seedPoints = guestSeedDataFactory.buildSeedKnowledgePoints(guestUser.getId());
        for (TutorKnowledgePoint point : seedPoints) {
            tutorKnowledgePointMapper.insert(point);
        }

        List<TutorReviewCard> seedCards = guestSeedDataFactory.buildSeedReviewCards(guestUser.getId(), seedPoints);
        for (TutorReviewCard card : seedCards) {
            tutorReviewCardMapper.insert(card);
        }

        String token = jwtUtil.generateToken(guestUser);
        return AuthResponse.builder()
                .token(token)
                .user(authService.toUserInfo(guestUser, true))
                .build();
    }

    private TutorUser insertUniqueGuestUser(OffsetDateTime now, OffsetDateTime expiresAt) {
        String encodedRandomPassword = passwordEncoder.encode(UUID.randomUUID().toString());
        for (int attempt = 0; attempt < MAX_USERNAME_RETRIES; attempt++) {
            String username = "guest_" + randomSuffix(RANDOM_ID_LENGTH);
            TutorUser candidate = TutorUser.builder()
                    .username(username)
                    .passwordHash(encodedRandomPassword)
                    .isGuest(true)
                    .expiresAt(expiresAt)
                    .createdAt(now)
                    .build();
            try {
                tutorUserMapper.insert(candidate);
                return candidate;
            } catch (DuplicateKeyException ignored) {
                // Retry with a fresh random suffix
            }
        }
        throw new IllegalStateException("无法生成唯一游客用户名，请稍后重试");
    }

    private String randomSuffix(int length) {
        StringBuilder sb = new StringBuilder(length);
        for (int i = 0; i < length; i++) {
            sb.append(ALPHANUM.charAt(secureRandom.nextInt(ALPHANUM.length())));
        }
        return sb.toString();
    }
}

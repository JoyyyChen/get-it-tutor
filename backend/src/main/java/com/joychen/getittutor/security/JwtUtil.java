package com.joychen.getittutor.security;

import com.joychen.getittutor.entity.TutorUser;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Date;

@Component
public class JwtUtil {

    private final SecretKey secretKey;
    private final long defaultExpirationHours;

    @Autowired
    public JwtUtil(JwtProperties properties) {
        this(properties.getSecret(), properties.getExpirationHours());
    }

    public JwtUtil(String secret, long defaultExpirationHours) {
        this.secretKey = buildSecretKey(secret);
        this.defaultExpirationHours = defaultExpirationHours;
    }

    public String generateToken(TutorUser user) {
        Instant now = Instant.now();
        Instant defaultExp = now.plus(defaultExpirationHours, ChronoUnit.HOURS);
        Instant exp = user.getExpiresAt() != null
                ? user.getExpiresAt().toInstant()
                : defaultExp;
        return generateToken(user.getId(), user.getUsername(), Boolean.TRUE.equals(user.getIsGuest()), exp);
    }

    public String generateToken(Long userId, String username, boolean isGuest, Instant expiresAt) {
        Instant now = Instant.now();
        return Jwts.builder()
                .subject(String.valueOf(userId))
                .claim("username", username)
                .claim("isGuest", isGuest)
                .issuedAt(Date.from(now))
                .expiration(Date.from(expiresAt))
                .signWith(secretKey, Jwts.SIG.HS256)
                .compact();
    }

    public JwtClaims parseToken(String token) {
        Claims claims = Jwts.parser()
                .verifyWith(secretKey)
                .build()
                .parseSignedClaims(token)
                .getPayload();

        Long userId = Long.parseLong(claims.getSubject());
        String username = claims.get("username", String.class);
        Boolean isGuest = claims.get("isGuest", Boolean.class);
        Instant expiresAt = claims.getExpiration().toInstant();

        return new JwtClaims(userId, username, Boolean.TRUE.equals(isGuest), expiresAt);
    }

    private SecretKey buildSecretKey(String secret) {
        byte[] keyBytes = secret.getBytes(StandardCharsets.UTF_8);
        if (keyBytes.length < 32) {
            try {
                keyBytes = MessageDigest.getInstance("SHA-256").digest(keyBytes);
            } catch (NoSuchAlgorithmException e) {
                throw new IllegalStateException("SHA-256 algorithm unavailable", e);
            }
        }
        return Keys.hmacShaKeyFor(keyBytes);
    }

    public record JwtClaims(Long userId, String username, boolean isGuest, Instant expiresAt) {
    }
}

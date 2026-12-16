package com.joychen.getittutor.security;

import io.jsonwebtoken.ExpiredJwtException;
import io.jsonwebtoken.JwtException;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.temporal.ChronoUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JwtUtilTest {

    private static final String SECRET = "unit-test-secret-key-at-least-32-bytes-long";

    private final JwtUtil jwtUtil = new JwtUtil(SECRET, 24);

    @Test
    void shouldGenerateAndParseValidToken() {
        Instant exp = Instant.now().plus(1, ChronoUnit.HOURS).truncatedTo(ChronoUnit.SECONDS);
        String token = jwtUtil.generateToken(42L, "alice", false, exp);

        JwtUtil.JwtClaims claims = jwtUtil.parseToken(token);
        assertThat(claims.userId()).isEqualTo(42L);
        assertThat(claims.username()).isEqualTo("alice");
        assertThat(claims.isGuest()).isFalse();
        assertThat(claims.expiresAt()).isEqualTo(exp);
    }

    @Test
    void shouldRejectExpiredToken() {
        Instant expiredAt = Instant.now().minus(5, ChronoUnit.MINUTES);
        String token = jwtUtil.generateToken(42L, "alice", true, expiredAt);

        assertThatThrownBy(() -> jwtUtil.parseToken(token))
                .isInstanceOf(ExpiredJwtException.class);
    }

    @Test
    void shouldRejectTamperedToken() {
        Instant exp = Instant.now().plus(1, ChronoUnit.HOURS);
        String token = jwtUtil.generateToken(42L, "alice", false, exp);
        String tampered = token.substring(0, token.length() - 4) + "AAAA";

        assertThatThrownBy(() -> jwtUtil.parseToken(tampered))
                .isInstanceOf(JwtException.class);
    }

    @Test
    void shouldRejectTokenSignedWithDifferentSecret() {
        JwtUtil otherUtil = new JwtUtil("another-completely-different-secret-key-32bytes", 24);
        String token = otherUtil.generateToken(7L, "bob", false, Instant.now().plus(1, ChronoUnit.HOURS));

        assertThatThrownBy(() -> jwtUtil.parseToken(token))
                .isInstanceOf(JwtException.class);
    }
}

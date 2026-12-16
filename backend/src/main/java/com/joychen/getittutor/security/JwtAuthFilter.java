package com.joychen.getittutor.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.joychen.getittutor.common.ApiResponse;
import com.joychen.getittutor.entity.TutorUser;
import com.joychen.getittutor.mapper.TutorUserMapper;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.util.Set;

@Component
@RequiredArgsConstructor
public class JwtAuthFilter extends OncePerRequestFilter {

    private static final String BEARER_PREFIX = "Bearer ";

    private static final Set<String> PUBLIC_PATHS = Set.of(
            "/api/auth/register",
            "/api/auth/login",
            "/api/auth/guest",
            "/api/health"
    );

    private final JwtUtil jwtUtil;
    private final TutorUserMapper tutorUserMapper;
    private final ObjectMapper objectMapper;

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        String path = request.getRequestURI();

        if (!path.startsWith("/api/")
                || HttpMethod.OPTIONS.matches(request.getMethod())
                || PUBLIC_PATHS.contains(path)) {
            filterChain.doFilter(request, response);
            return;
        }

        String authHeader = request.getHeader(HttpHeaders.AUTHORIZATION);
        if (authHeader == null || !authHeader.startsWith(BEARER_PREFIX)) {
            writeUnauthorized(response, "未提供有效的访问令牌");
            return;
        }

        String token = authHeader.substring(BEARER_PREFIX.length()).trim();
        if (token.isEmpty()) {
            writeUnauthorized(response, "未提供有效的访问令牌");
            return;
        }

        JwtUtil.JwtClaims claims;
        try {
            claims = jwtUtil.parseToken(token);
        } catch (Exception ex) {
            writeUnauthorized(response, "访问令牌无效或已过期");
            return;
        }

        TutorUser user = tutorUserMapper.selectById(claims.userId());
        if (user == null) {
            writeUnauthorized(response, "用户不存在或已失效");
            return;
        }

        if (Boolean.TRUE.equals(user.getIsGuest())
                && user.getExpiresAt() != null
                && user.getExpiresAt().isBefore(OffsetDateTime.now())) {
            writeUnauthorized(response, "临时游客账号已过期");
            return;
        }

        try {
            UserContext.set(new UserContext.CurrentUser(
                    user.getId(),
                    user.getUsername(),
                    Boolean.TRUE.equals(user.getIsGuest()),
                    user.getExpiresAt()
            ));
            filterChain.doFilter(request, response);
        } finally {
            UserContext.clear();
        }
    }

    private void writeUnauthorized(HttpServletResponse response, String message) throws IOException {
        response.setStatus(HttpStatus.UNAUTHORIZED.value());
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.getWriter().write(objectMapper.writeValueAsString(ApiResponse.error(401, message)));
    }
}

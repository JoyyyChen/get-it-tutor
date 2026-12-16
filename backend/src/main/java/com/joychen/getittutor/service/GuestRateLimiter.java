package com.joychen.getittutor.service;

import com.joychen.getittutor.common.BusinessException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.concurrent.ConcurrentHashMap;

@Component
@RequiredArgsConstructor
public class GuestRateLimiter {

    private static final Duration WINDOW = Duration.ofMinutes(1);

    private final GuestProperties guestProperties;
    private final ConcurrentHashMap<String, Deque<Instant>> ipRequests = new ConcurrentHashMap<>();

    public void checkAndConsume(String clientIp) {
        String key = (clientIp == null || clientIp.isBlank()) ? "unknown" : clientIp.trim();
        Instant now = Instant.now();
        Instant cutoff = now.minus(WINDOW);

        Deque<Instant> timestamps = ipRequests.computeIfAbsent(key, k -> new ArrayDeque<>());
        synchronized (timestamps) {
            while (!timestamps.isEmpty() && timestamps.peekFirst().isBefore(cutoff)) {
                timestamps.pollFirst();
            }
            if (timestamps.size() >= guestProperties.getRateLimitPerMinute()) {
                throw BusinessException.tooManyRequests("游客体验创建过于频繁，请 1 分钟后再试");
            }
            timestamps.addLast(now);
        }
    }

    public void reset() {
        ipRequests.clear();
    }
}

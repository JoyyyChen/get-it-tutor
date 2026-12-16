package com.joychen.getittutor.security;

import java.time.OffsetDateTime;

public final class UserContext {

    private static final ThreadLocal<CurrentUser> HOLDER = new ThreadLocal<>();

    private UserContext() {
    }

    public static void set(CurrentUser user) {
        HOLDER.set(user);
    }

    public static CurrentUser get() {
        return HOLDER.get();
    }

    public static Long getUserId() {
        CurrentUser user = HOLDER.get();
        return user != null ? user.userId() : null;
    }

    public static void clear() {
        HOLDER.remove();
    }

    public record CurrentUser(Long userId, String username, boolean isGuest, OffsetDateTime expiresAt) {
    }
}

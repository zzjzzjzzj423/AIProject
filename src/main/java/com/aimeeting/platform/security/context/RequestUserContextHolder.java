package com.aimeeting.platform.security.context;

import com.aimeeting.platform.common.exception.UnauthorizedException;

public final class RequestUserContextHolder {

    private static final ThreadLocal<CurrentRequestUser> HOLDER = new ThreadLocal<>();

    private RequestUserContextHolder() {
    }

    public static void set(CurrentRequestUser currentRequestUser) {
        HOLDER.set(currentRequestUser);
    }

    public static CurrentRequestUser get() {
        return HOLDER.get();
    }

    public static CurrentRequestUser require() {
        CurrentRequestUser currentRequestUser = HOLDER.get();
        if (currentRequestUser == null) {
            throw new UnauthorizedException("UNAUTHORIZED", "Authentication required");
        }
        return currentRequestUser;
    }

    public static void clear() {
        HOLDER.remove();
    }
}

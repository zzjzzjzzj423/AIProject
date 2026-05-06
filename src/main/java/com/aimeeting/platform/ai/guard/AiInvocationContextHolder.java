package com.aimeeting.platform.ai.guard;

public final class AiInvocationContextHolder {

    private static final ThreadLocal<AiInvocationContext> HOLDER = new ThreadLocal<>();

    private AiInvocationContextHolder() {
    }

    public static void set(AiInvocationContext context) {
        HOLDER.set(context);
    }

    public static AiInvocationContext get() {
        return HOLDER.get();
    }

    public static void clear() {
        HOLDER.remove();
    }
}

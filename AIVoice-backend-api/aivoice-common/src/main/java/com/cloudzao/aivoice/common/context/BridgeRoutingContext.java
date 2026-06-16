package com.cloudzao.aivoice.common.context;

import java.util.UUID;

/**
 * Chat 请求到 Relay 的路由上下文（ThreadLocal）。
 */
public final class BridgeRoutingContext {

    private static final ThreadLocal<Holder> CONTEXT = new ThreadLocal<>();

    private BridgeRoutingContext() {
    }

    public static void set(UUID userId, String bridgeId) {
        CONTEXT.set(new Holder(userId, bridgeId));
    }

    public static UUID getUserId() {
        Holder holder = CONTEXT.get();
        return holder != null ? holder.userId : null;
    }

    public static String getBridgeId() {
        Holder holder = CONTEXT.get();
        return holder != null ? holder.bridgeId : null;
    }

    public static void clear() {
        CONTEXT.remove();
    }

    private record Holder(UUID userId, String bridgeId) {
    }
}

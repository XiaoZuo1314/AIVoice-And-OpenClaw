package com.cloudzao.aivoice.common.exception;

import org.springframework.util.StringUtils;

/**
 * 业务错误码 → 中文用户提示。
 * <p>
 * {@code code} 保持英文机器可读；{@code detail} 供前端直接展示。
 *
 * @author cloudzao
 * @date 2026-06-17
 */
public final class BusinessErrorMessages {

    private BusinessErrorMessages() {
    }

    /**
     * 解析结果：机器码 + 中文标题 + 中文详情。
     *
     * @param code   错误码，如 {@code CONVERSATION_NOT_FOUND}
     * @param title  中文标题
     * @param detail 中文详情，可直接展示给用户
     */
    public record Resolved(String code, String title, String detail) {
    }

    /**
     * 解析 {@link IllegalArgumentException} 的业务错误。
     *
     * @param ex 业务参数异常
     * @return 含中文 title/detail 的解析结果
     */
    public static Resolved resolveIllegalArgument(IllegalArgumentException ex) {
        String raw = ex.getMessage();
        if (!StringUtils.hasText(raw)) {
            return new Resolved("BAD_REQUEST", "请求错误", "请求参数错误");
        }
        String code = extractCode(raw);
        return new Resolved(code, titleFor(code), detailFor(code, raw));
    }

    /**
     * 解析 {@link OpenClawException} 的业务/上游错误。
     *
     * @param ex OpenClaw 调用异常
     * @return 含中文 title/detail 的解析结果
     */
    public static Resolved resolveOpenClaw(OpenClawException ex) {
        String body = ex.getUpstreamBody();
        if (!StringUtils.hasText(body)) {
            return new Resolved("GATEWAY_UPSTREAM", "上游错误",
                    "OpenClaw 上游返回错误（HTTP " + ex.getStatus() + "）");
        }
        if (body.contains("unreachable") || body.contains("不可达")) {
            return new Resolved("GATEWAY_UNREACHABLE", "服务不可用",
                    "OpenClaw 网关不可达，请确认本机 Bridge 与 Gateway 已启动");
        }
        String code = extractCode(body);
        if (isKnownCode(code)) {
            return new Resolved(code, titleFor(code), detailFor(code, body));
        }
        return new Resolved("GATEWAY_UPSTREAM", "上游错误",
                "OpenClaw 上游返回错误（HTTP " + ex.getStatus() + "）");
    }

    /**
     * 解析通用运行时异常（聊天内部错误等）。
     *
     * @param error 异常
     * @return 解析结果
     */
    public static Resolved resolveGeneric(Throwable error) {
        String raw = error.getMessage();
        if (!StringUtils.hasText(raw)) {
            return new Resolved("CHAT_INTERNAL", "服务器错误", "服务器内部错误");
        }
        String code = extractCode(raw);
        if (isKnownCode(code)) {
            return new Resolved(code, titleFor(code), detailFor(code, raw));
        }
        return new Resolved("CHAT_INTERNAL", "服务器错误", raw);
    }

    private static String extractCode(String raw) {
        if (raw.startsWith("INVALID_MAC:")) {
            return "INVALID_MAC";
        }
        int colon = raw.indexOf(':');
        String token = colon > 0 ? raw.substring(0, colon).trim() : raw.trim();
        if (token.matches("[A-Z][A-Z0-9_]*")) {
            return token;
        }
        return raw;
    }

    private static boolean isKnownCode(String code) {
        return switch (code) {
            case "CONVERSATION_NOT_FOUND",
                 "USER_ID_REQUIRED",
                 "CONVERSATION_VERSION_CONFLICT",
                 "TURN_NOT_FOUND",
                 "DEVICE_NOT_FOUND",
                 "INVALID_MAC",
                 "BRIDGE_ID_REQUIRED",
                 "BRIDGE_OFFLINE",
                 "BRIDGE_NOT_ONLINE",
                 "BRIDGE_TASK_TIMEOUT",
                 "BRIDGE_STREAM_TIMEOUT",
                 "BRIDGE_TASK_FAILED",
                 "BRIDGE_STREAM_FAILED",
                 "BRIDGE_MODELS_TIMEOUT",
                 "BRIDGE_MODELS_FAILED",
                 "GATEWAY_UNREACHABLE",
                 "GATEWAY_UPSTREAM",
                 "CHAT_INTERNAL" -> true;
            default -> false;
        };
    }

    private static String titleFor(String code) {
        return switch (code) {
            case "CONVERSATION_NOT_FOUND", "TURN_NOT_FOUND", "DEVICE_NOT_FOUND" -> "资源不存在";
            case "USER_ID_REQUIRED" -> "未授权";
            case "CONVERSATION_VERSION_CONFLICT" -> "版本冲突";
            case "INVALID_MAC", "BRIDGE_ID_REQUIRED", "BAD_REQUEST" -> "请求错误";
            case "BRIDGE_OFFLINE", "BRIDGE_NOT_ONLINE", "BRIDGE_TASK_TIMEOUT",
                 "BRIDGE_STREAM_TIMEOUT", "BRIDGE_MODELS_TIMEOUT", "GATEWAY_UNREACHABLE" -> "服务不可用";
            case "GATEWAY_UPSTREAM", "BRIDGE_TASK_FAILED", "BRIDGE_STREAM_FAILED", "BRIDGE_MODELS_FAILED" ->
                    "上游错误";
            case "CHAT_INTERNAL" -> "服务器错误";
            default -> "请求错误";
        };
    }

    private static String detailFor(String code, String raw) {
        return switch (code) {
            case "CONVERSATION_NOT_FOUND" -> "会话不存在或已删除";
            case "USER_ID_REQUIRED" -> "未绑定用户，请先完成设备鉴权";
            case "CONVERSATION_VERSION_CONFLICT" -> "会话已被其他客户端修改，请刷新后重试";
            case "TURN_NOT_FOUND" -> "对话轮次不存在";
            case "DEVICE_NOT_FOUND" -> "设备不存在" + suffixAfterColon(raw);
            case "INVALID_MAC" -> "MAC 地址格式非法";
            case "BRIDGE_ID_REQUIRED" -> "缺少设备标识，请携带 X-Device-Id 请求头";
            case "BRIDGE_OFFLINE", "BRIDGE_NOT_ONLINE" -> "设备 Bridge 未在线，请确认本机 Bridge 已连接";
            case "BRIDGE_TASK_TIMEOUT" -> "Bridge 任务执行超时，请稍后重试";
            case "BRIDGE_STREAM_TIMEOUT" -> "Bridge 流式响应超时，请稍后重试";
            case "BRIDGE_TASK_FAILED" -> "Bridge 任务执行失败" + suffixAfterColon(raw);
            case "BRIDGE_STREAM_FAILED" -> "Bridge 流式对话失败" + suffixAfterColon(raw);
            case "BRIDGE_MODELS_TIMEOUT" -> "获取模型列表超时";
            case "BRIDGE_MODELS_FAILED" -> "获取模型列表失败" + suffixAfterColon(raw);
            case "GATEWAY_UNREACHABLE" -> "OpenClaw 网关不可达，请确认本机 Gateway 已启动";
            case "GATEWAY_UPSTREAM" -> "OpenClaw 上游服务错误";
            case "CHAT_INTERNAL" -> "聊天服务内部错误";
            case "BAD_REQUEST" -> "请求参数错误";
            default -> raw;
        };
    }

    private static String suffixAfterColon(String raw) {
        int i = raw.indexOf(':');
        if (i < 0) {
            return "";
        }
        String tail = raw.substring(i + 1).trim();
        return tail.isEmpty() ? "" : "：" + tail;
    }
}

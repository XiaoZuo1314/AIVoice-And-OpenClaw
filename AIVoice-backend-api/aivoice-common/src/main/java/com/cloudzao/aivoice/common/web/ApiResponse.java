package com.cloudzao.aivoice.common.web;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 统一业务 JSON 响应信封。
 * <p>
 * HTTP 状态码与 {@code code} 字段保持一致；业务数据放在 {@code data}。
 *
 * @param code    业务/HTTP 状态码，成功为 200
 * @param message 中文提示，可直接展示给用户
 * @param data    业务载荷；失败时通常为 null 或扩展信息（如 fieldErrors）
 * @author cloudzao
 * @date 2026-06-17
 */
@Schema(name = "ApiResponse", description = "统一业务 JSON 响应信封")
public record ApiResponse<T>(
        @Schema(description = "业务/HTTP 状态码", example = "200")
        int code,
        @Schema(description = "中文提示", example = "操作成功")
        String message,
        @Schema(description = "业务数据载荷")
        T data
) {

    public static final String DEFAULT_SUCCESS_MESSAGE = "操作成功";
    public static final String DELETE_SUCCESS_MESSAGE = "删除成功";

    /**
     * 成功响应，默认 message。
     *
     * @param data 业务数据
     * @return code=200 的信封
     */
    public static <T> ApiResponse<T> success(T data) {
        return success(DEFAULT_SUCCESS_MESSAGE, data);
    }

    /**
     * 成功响应，自定义 message。
     *
     * @param message 中文提示
     * @param data    业务数据
     * @return code=200 的信封
     */
    public static <T> ApiResponse<T> success(String message, T data) {
        return new ApiResponse<>(200, message, data);
    }

    /**
     * 失败响应，无扩展 data。
     *
     * @param code    HTTP/业务错误码
     * @param message 中文错误描述
     * @return 失败信封
     */
    public static ApiResponse<Void> fail(int code, String message) {
        return fail(code, message, null);
    }

    /**
     * 失败响应，可携带扩展 data（如 fieldErrors、upstream 信息）。
     *
     * @param code    HTTP/业务错误码
     * @param message 中文错误描述
     * @param data    扩展信息；可为 null
     * @return 失败信封
     */
    public static <T> ApiResponse<T> fail(int code, String message, T data) {
        return new ApiResponse<>(code, message, data);
    }
}

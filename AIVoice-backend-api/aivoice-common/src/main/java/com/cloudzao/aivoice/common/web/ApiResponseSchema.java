package com.cloudzao.aivoice.common.web;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * OpenAPI 文档用：统一响应信封 schema 占位。
 * <p>
 * 实际业务数据在 {@code data} 字段内，类型因端点而异。
 */
@Schema(description = "统一业务响应信封：code / message / data")
public class ApiResponseSchema {

    @Schema(description = "业务/HTTP 状态码，成功为 200", example = "200")
    public int code;

    @Schema(description = "中文提示", example = "操作成功")
    public String message;

    @Schema(description = "业务数据载荷")
    public Object data;
}

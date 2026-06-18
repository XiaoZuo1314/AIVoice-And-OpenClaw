package com.cloudzao.aivoice.user.controller.dto;

import jakarta.validation.constraints.NotBlank;

public record BindAndProvisionRequest(
        @NotBlank(message = "code 不能为空") String code,
        @NotBlank(message = "mac 不能为空") String mac
) {
}

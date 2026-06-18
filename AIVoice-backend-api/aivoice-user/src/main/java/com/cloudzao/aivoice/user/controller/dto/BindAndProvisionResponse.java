package com.cloudzao.aivoice.user.controller.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.UUID;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record BindAndProvisionResponse(
        UUID userId,
        String deviceId,
        String mac,
        String apiKey,
        String keyPrefix,
        boolean hasActiveKey,
        String installCommandLinux,
        String installCommandWindows
) {
}

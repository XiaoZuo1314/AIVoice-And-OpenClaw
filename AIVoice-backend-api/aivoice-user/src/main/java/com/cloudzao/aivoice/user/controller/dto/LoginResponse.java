package com.cloudzao.aivoice.user.controller.dto;

public record LoginResponse(
        String tokenType,
        String accessToken,
        long expiresIn
) {
}

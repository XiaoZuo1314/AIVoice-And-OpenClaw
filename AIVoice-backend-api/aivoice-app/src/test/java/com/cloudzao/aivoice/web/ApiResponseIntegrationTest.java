package com.cloudzao.aivoice.web;

import com.cloudzao.aivoice.user.auth.AdminCredentialsProperties;
import com.cloudzao.aivoice.user.auth.JwtTokenService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;
import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class ApiResponseIntegrationTest {

    private static final String PROVISION_PATH = "/api/v1/admin/devices/provision";

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JwtTokenService jwtTokenService;

    @Autowired
    private AdminCredentialsProperties adminCreds;

    @Test
    @DisplayName("成功响应封装为 {code, message, data}")
    void successResponse_wrappedInApiResponse() throws Exception {
        String deviceId = "api-resp-" + UUID.randomUUID();
        String token = jwtTokenService.issue(adminCreds.username(), List.of("ADMIN"));

        mvc.perform(post(PROVISION_PATH)
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"deviceId\":\"" + deviceId + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.message").value("操作成功"))
                .andExpect(jsonPath("$.data.deviceId").value(deviceId))
                .andExpect(jsonPath("$.data.apiKey").isNotEmpty());
    }

    @Test
    @DisplayName("失败响应封装为 {code, message, data:null}")
    void errorResponse_wrappedInApiResponse() throws Exception {
        String token = jwtTokenService.issue(adminCreds.username(), List.of("ADMIN"));

        mvc.perform(post(PROVISION_PATH)
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"deviceId\":\"  \"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(400))
                .andExpect(jsonPath("$.data").isEmpty());
    }
}

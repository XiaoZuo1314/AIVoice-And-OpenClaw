package com.cloudzao.aivoice.provisioning;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.cloudzao.aivoice.user.auth.AdminCredentialsProperties;
import com.cloudzao.aivoice.user.auth.JwtTokenService;
import com.cloudzao.aivoice.user.domain.ApiKeyStatus;
import com.cloudzao.aivoice.user.entity.BridgeApiKey;
import com.cloudzao.aivoice.user.mapper.BridgeApiKeyMapper;
import com.cloudzao.aivoice.user.mapper.BridgeDeviceMapper;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class DeviceProvisioningMultiDeviceIntegrationTest {

    private static final String PROVISION_PATH = "/api/v1/admin/devices/provision";

    @Autowired
    private MockMvc mvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private JwtTokenService jwtTokenService;

    @Autowired
    private AdminCredentialsProperties adminCreds;

    @Autowired
    private BridgeApiKeyMapper apiKeyMapper;

    @Test
    @DisplayName("同一 user 下两个 device 各自保留独立 active key")
    void provision_twoDevicesUnderSameUser_keepIndependentActiveKeys() throws Exception {
        String token = adminToken();
        String deviceA = "multi-a-" + UUID.randomUUID();
        String deviceB = "multi-b-" + UUID.randomUUID();

        UUID userA = callProvision(token, deviceA);
        UUID userB = callProvision(token, deviceB);

        assertThat(userA).isNotEqualTo(userB);

        List<BridgeApiKey> keysA = apiKeyMapper.selectList(
                new LambdaQueryWrapper<BridgeApiKey>()
                        .eq(BridgeApiKey::getDeviceId, deviceA)
                        .eq(BridgeApiKey::getStatus, ApiKeyStatus.active));
        List<BridgeApiKey> keysB = apiKeyMapper.selectList(
                new LambdaQueryWrapper<BridgeApiKey>()
                        .eq(BridgeApiKey::getDeviceId, deviceB)
                        .eq(BridgeApiKey::getStatus, ApiKeyStatus.active));

        assertThat(keysA).hasSize(1);
        assertThat(keysB).hasSize(1);
        assertThat(keysA.getFirst().getDeviceId()).isEqualTo(deviceA);
        assertThat(keysB.getFirst().getDeviceId()).isEqualTo(deviceB);
    }

    private String adminToken() {
        return jwtTokenService.issue(adminCreds.username(), List.of("ADMIN"));
    }

    private UUID callProvision(String token, String deviceId) throws Exception {
        MvcResult result = mvc.perform(post(PROVISION_PATH)
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"deviceId\":\"" + deviceId + "\"}"))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode body = objectMapper.readTree(result.getResponse().getContentAsString());
        return UUID.fromString(body.get("data").get("userId").asText());
    }
}

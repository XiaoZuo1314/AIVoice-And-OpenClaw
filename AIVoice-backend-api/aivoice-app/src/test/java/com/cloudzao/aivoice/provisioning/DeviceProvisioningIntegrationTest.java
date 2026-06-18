package com.cloudzao.aivoice.provisioning;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.cloudzao.aivoice.user.auth.AdminCredentialsProperties;
import com.cloudzao.aivoice.user.auth.JwtTokenService;
import com.cloudzao.aivoice.user.domain.ApiKeyStatus;
import com.cloudzao.aivoice.user.entity.BridgeApiKey;
import com.cloudzao.aivoice.user.entity.BridgeDevice;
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
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Provisioning 接口端到端测试：覆盖鉴权、首次配发、幂等轮换、入参校验四种场景。
 *
 * <p>每个测试用不同 deviceId 互相隔离，避免测试间的数据污染（H2 mem 在测试类内共享）。</p>
 */
@SpringBootTest
@AutoConfigureMockMvc
class DeviceProvisioningIntegrationTest {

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
    private BridgeDeviceMapper deviceMapper;

    @Autowired
    private BridgeApiKeyMapper apiKeyMapper;

    @Test
    @DisplayName("不带 Bearer token 调 provisioning → 401")
    void provision_withoutToken_unauthorized() throws Exception {
        mvc.perform(post(PROVISION_PATH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"deviceId\":\"any\"}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("首次 provision 新 deviceId → 200，落库 1 user + 1 device + 1 active key")
    void provision_newDevice_createsAllRecords() throws Exception {
        String deviceId = "test-new-" + UUID.randomUUID();
        String token = adminToken();

        MvcResult result = mvc.perform(post(PROVISION_PATH)
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"deviceId\":\"" + deviceId + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.deviceId").value(deviceId))
                .andExpect(jsonPath("$.data.userId").isNotEmpty())
                .andExpect(jsonPath("$.data.apiKey").isNotEmpty())
                .andExpect(jsonPath("$.data.keyPrefix").isNotEmpty())
                .andReturn();

        JsonNode body = objectMapper.readTree(result.getResponse().getContentAsString());
        UUID userId = UUID.fromString(body.get("data").get("userId").asText());
        String apiKey = body.get("data").get("apiKey").asText();

        BridgeDevice device = deviceMapper.selectOne(
                new LambdaQueryWrapper<BridgeDevice>().eq(BridgeDevice::getDeviceId, deviceId));
        assertThat(device).isNotNull();
        assertThat(device.getUserId()).isEqualTo(userId);
        assertThat(device.getBridgeId()).as("Python 路径不写 bridge_id").isNull();
        assertThat(device.getMac()).as("Python 路径不写 mac").isNull();

        List<BridgeApiKey> activeKeys = apiKeyMapper.selectList(
                new LambdaQueryWrapper<BridgeApiKey>()
                        .eq(BridgeApiKey::getUserId, userId)
                        .eq(BridgeApiKey::getStatus, ApiKeyStatus.active));
        assertThat(activeKeys).hasSize(1);
        assertThat(apiKey).startsWith("ock_");
    }

    @Test
    @DisplayName("同 deviceId 重复 provision → 同 user，老 key 被 revoke，新 key active")
    void provision_existingDevice_rotatesKey() throws Exception {
        String deviceId = "test-rotate-" + UUID.randomUUID();
        String token = adminToken();

        UUID firstUserId = callProvision(token, deviceId);
        UUID secondUserId = callProvision(token, deviceId);

        assertThat(secondUserId).as("同 deviceId 必须复用同一个 user").isEqualTo(firstUserId);

        List<BridgeApiKey> all = apiKeyMapper.selectList(
                new LambdaQueryWrapper<BridgeApiKey>().eq(BridgeApiKey::getUserId, firstUserId));
        long active = all.stream().filter(k -> k.getStatus() == ApiKeyStatus.active).count();
        long revoked = all.stream().filter(k -> k.getStatus() == ApiKeyStatus.revoked).count();
        assertThat(active).as("当前只能有 1 个 active key").isEqualTo(1L);
        assertThat(revoked).as("第一次 provision 留下的老 key 应被 revoke").isEqualTo(1L);

        long deviceRows = deviceMapper.selectCount(
                new LambdaQueryWrapper<BridgeDevice>().eq(BridgeDevice::getDeviceId, deviceId));
        assertThat(deviceRows).as("bridge_device 复用同一行，不重复插入").isEqualTo(1L);
    }

    @Test
    @DisplayName("空 deviceId → 400")
    void provision_blankDeviceId_badRequest() throws Exception {
        mvc.perform(post(PROVISION_PATH)
                        .header("Authorization", "Bearer " + adminToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"deviceId\":\"  \"}"))
                .andExpect(status().isBadRequest());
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

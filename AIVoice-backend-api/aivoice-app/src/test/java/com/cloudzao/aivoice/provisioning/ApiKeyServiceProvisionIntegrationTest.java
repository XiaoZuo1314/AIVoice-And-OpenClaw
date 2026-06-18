package com.cloudzao.aivoice.provisioning;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.cloudzao.aivoice.user.auth.AdminCredentialsProperties;
import com.cloudzao.aivoice.user.auth.JwtTokenService;
import com.cloudzao.aivoice.user.domain.ApiKeyStatus;
import com.cloudzao.aivoice.user.entity.BridgeApiKey;
import com.cloudzao.aivoice.user.mapper.BridgeApiKeyMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class ApiKeyServiceProvisionIntegrationTest {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JwtTokenService jwtTokenService;

    @Autowired
    private AdminCredentialsProperties adminCreds;

    @Autowired
    private BridgeApiKeyMapper apiKeyMapper;

    @Test
    @DisplayName("重复 provision 同一 device 只撤销该 device 的 active key")
    void provision_sameDevice_onlyRevokesThatDeviceKey() throws Exception {
        String deviceId = "provision-only-" + UUID.randomUUID();
        String token = jwtTokenService.issue(adminCreds.username(), List.of("ADMIN"));

        mvc.perform(post("/api/v1/admin/devices/provision")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"deviceId\":\"" + deviceId + "\"}"))
                .andExpect(status().isOk());
        mvc.perform(post("/api/v1/admin/devices/provision")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"deviceId\":\"" + deviceId + "\"}"))
                .andExpect(status().isOk());

        List<BridgeApiKey> keys = apiKeyMapper.selectList(
                new LambdaQueryWrapper<BridgeApiKey>().eq(BridgeApiKey::getDeviceId, deviceId));
        long active = keys.stream().filter(k -> k.getStatus() == ApiKeyStatus.active).count();
        long revoked = keys.stream().filter(k -> k.getStatus() == ApiKeyStatus.revoked).count();
        assertThat(active).isEqualTo(1);
        assertThat(revoked).isEqualTo(1);
        assertThat(keys).allMatch(k -> deviceId.equals(k.getDeviceId()));
    }
}

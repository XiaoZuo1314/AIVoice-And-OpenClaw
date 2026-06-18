package com.cloudzao.aivoice.provisioning;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.cloudzao.aivoice.user.domain.ApiKeyStatus;
import com.cloudzao.aivoice.user.entity.AivoiceUser;
import com.cloudzao.aivoice.user.entity.BridgeApiKey;
import com.cloudzao.aivoice.user.entity.BridgeDevice;
import com.cloudzao.aivoice.user.mapper.AivoiceUserMapper;
import com.cloudzao.aivoice.user.mapper.BridgeApiKeyMapper;
import com.cloudzao.aivoice.user.mapper.BridgeDeviceMapper;
import com.cloudzao.aivoice.user.wechat.WeChatAuthClient;
import com.cloudzao.aivoice.user.wechat.WeChatAuthException;
import com.cloudzao.aivoice.user.wechat.WeChatSession;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 小程序 C 端 bind-and-provision / reset-key 端到端测试（Mock 微信 code2session）。
 */
@SpringBootTest
@AutoConfigureMockMvc
class DeviceBindIntegrationTest {

    private static final String BIND_PATH = "/api/v1/devices/bind-and-provision";
    private static final String RESET_PATH = "/api/v1/devices/reset-key";

    private String macForTest() {
        String hex = UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase();
        return String.format("%s:%s:%s:%s:%s:%s",
                hex.substring(0, 2), hex.substring(2, 4), hex.substring(4, 6),
                hex.substring(6, 8), hex.substring(8, 10), hex.substring(10, 12));
    }

    private static String deviceIdFromMac(String mac) {
        String hex = mac.replace(":", "");
        return "SN-" + hex;
    }

    @Autowired
    private MockMvc mvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private AivoiceUserMapper userMapper;

    @Autowired
    private BridgeDeviceMapper deviceMapper;

    @Autowired
    private BridgeApiKeyMapper apiKeyMapper;

    @MockBean
    private WeChatAuthClient weChatAuthClient;

    @BeforeEach
    void mockWeChat() {
        when(weChatAuthClient.code2Session(anyString()))
                .thenAnswer(inv -> new WeChatSession("openid-" + inv.getArgument(0), "union-test"));
    }

    @Test
    @DisplayName("首次 bind-and-provision → 200，落库 user/device/key，返回安装命令")
    void bind_firstTime_createsRecordsAndReturnsKey() throws Exception {
        String mac = macForTest();
        String deviceId = deviceIdFromMac(mac);
        String code = "code-" + UUID.randomUUID();

        MvcResult result = mvc.perform(post(BIND_PATH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"" + code + "\",\"mac\":\"" + mac + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.deviceId").value(deviceId))
                .andExpect(jsonPath("$.data.mac").value(mac))
                .andExpect(jsonPath("$.data.apiKey").isNotEmpty())
                .andExpect(jsonPath("$.data.hasActiveKey").value(true))
                .andExpect(jsonPath("$.data.installCommandLinux").isNotEmpty())
                .andExpect(jsonPath("$.data.installCommandWindows").isNotEmpty())
                .andReturn();

        JsonNode body = objectMapper.readTree(result.getResponse().getContentAsString());
        UUID userId = UUID.fromString(body.get("data").get("userId").asText());

        AivoiceUser user = userMapper.selectById(userId);
        assertThat(user.getWechatOpenid()).isEqualTo("openid-" + code);

        BridgeDevice device = deviceMapper.selectOne(
                new LambdaQueryWrapper<BridgeDevice>().eq(BridgeDevice::getDeviceId, deviceId));
        assertThat(device).isNotNull();
        assertThat(device.getMac()).isEqualTo(mac);
        assertThat(device.getUserId()).isEqualTo(userId);

        List<BridgeApiKey> keys = apiKeyMapper.selectList(
                new LambdaQueryWrapper<BridgeApiKey>()
                        .eq(BridgeApiKey::getDeviceId, deviceId)
                        .eq(BridgeApiKey::getStatus, ApiKeyStatus.active));
        assertThat(keys).hasSize(1);
    }

    @Test
    @DisplayName("重复 bind-and-provision → 不轮换 key，apiKey 为空")
    void bind_repeat_doesNotRotateKey() throws Exception {
        String mac = macForTest();
        String deviceId = deviceIdFromMac(mac);
        String code = "code-repeat-" + UUID.randomUUID();
        mvc.perform(post(BIND_PATH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"" + code + "\",\"mac\":\"" + mac + "\"}"))
                .andExpect(status().isOk());

        MvcResult second = mvc.perform(post(BIND_PATH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"" + code + "\",\"mac\":\"" + mac + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.apiKey").doesNotExist())
                .andExpect(jsonPath("$.data.hasActiveKey").value(true))
                .andExpect(jsonPath("$.data.keyPrefix").isNotEmpty())
                .andReturn();

        JsonNode body = objectMapper.readTree(second.getResponse().getContentAsString());
        assertThat(body.get("data").has("installCommandLinux")).isFalse();

        long activeCount = apiKeyMapper.selectCount(
                new LambdaQueryWrapper<BridgeApiKey>()
                        .eq(BridgeApiKey::getDeviceId, deviceId)
                        .eq(BridgeApiKey::getStatus, ApiKeyStatus.active));
        assertThat(activeCount).isEqualTo(1L);
    }

    @Test
    @DisplayName("reset-key → 轮换 key 并返回新安装命令")
    void resetKey_rotatesKey() throws Exception {
        String mac = macForTest();
        String deviceId = deviceIdFromMac(mac);
        String code = "code-reset-" + UUID.randomUUID();
        mvc.perform(post(BIND_PATH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"" + code + "\",\"mac\":\"" + mac + "\"}"))
                .andExpect(status().isOk());

        MvcResult reset = mvc.perform(post(RESET_PATH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"" + code + "\",\"mac\":\"" + mac + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.apiKey").isNotEmpty())
                .andExpect(jsonPath("$.data.installCommandLinux").isNotEmpty())
                .andReturn();

        JsonNode body = objectMapper.readTree(reset.getResponse().getContentAsString());
        assertThat(body.get("data").get("apiKey").asText()).startsWith("ock_");

        List<BridgeApiKey> all = apiKeyMapper.selectList(
                new LambdaQueryWrapper<BridgeApiKey>().eq(BridgeApiKey::getDeviceId, deviceId));
        long active = all.stream().filter(k -> k.getStatus() == ApiKeyStatus.active).count();
        long revoked = all.stream().filter(k -> k.getStatus() == ApiKeyStatus.revoked).count();
        assertThat(active).isEqualTo(1L);
        assertThat(revoked).isEqualTo(1L);
    }

    @Test
    @DisplayName("非法 MAC → 400 INVALID_MAC")
    void bind_invalidMac_badRequest() throws Exception {
        mvc.perform(post(BIND_PATH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"bad-mac-code\",\"mac\":\"not-a-mac\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("device 已属其他用户 → 403 DEVICE_ALREADY_BOUND")
    void bind_deviceOwnedByOtherUser_forbidden() throws Exception {
        String mac = macForTest();
        String deviceId = deviceIdFromMac(mac);
        AivoiceUser otherUser = AivoiceUser.forWeChatUser("other-openid-" + UUID.randomUUID(), null);
        userMapper.insert(otherUser);
        deviceMapper.insert(BridgeDevice.forWeChatBoundDevice(otherUser.getId(), deviceId, mac));

        mvc.perform(post(BIND_PATH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"code-conflict-" + UUID.randomUUID()
                                + "\",\"mac\":\"" + mac + "\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(403));
    }

    @Test
    @DisplayName("微信 code 无效 → 401 WECHAT_AUTH_FAILED")
    void bind_wechatAuthFailed_unauthorized() throws Exception {
        when(weChatAuthClient.code2Session(anyString()))
                .thenThrow(new WeChatAuthException("WECHAT_AUTH_FAILED", "WeChat rejected code"));

        mvc.perform(post(BIND_PATH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"invalid-code\",\"mac\":\"AA:BB:CC:DD:EE:FF\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(401));
    }
}

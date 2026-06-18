package com.cloudzao.aivoice.user.service;

import com.cloudzao.aivoice.common.config.BridgePublicProperties;
import org.springframework.stereotype.Component;

/**
 * 拼装 Bridge 一键安装命令（Linux curl / Windows PowerShell）。
 */
@Component
public class BridgeInstallCommandBuilder {

    private final BridgePublicProperties properties;

    public BridgeInstallCommandBuilder(BridgePublicProperties properties) {
        this.properties = properties;
    }

    public String linuxCommand(String apiKey, String deviceId) {
        return "curl -fsSL " + properties.baseUrl() + "/static/bridge/install.sh | bash -s -- "
                + "--api-key " + apiKey + " --device-id " + deviceId;
    }

    public String windowsCommand(String apiKey, String deviceId) {
        return "iwr -useb " + properties.baseUrl() + "/static/bridge/install.ps1 | iex; "
                + "install.ps1 -ApiKey " + apiKey + " -DeviceId " + deviceId;
    }
}

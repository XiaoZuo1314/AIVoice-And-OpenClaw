package com.cloudzao.aivoice.bridge.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

@Slf4j
public final class BridgeConfigLoader {

    private BridgeConfigLoader() {
    }

    public static Path configPath() {
        String localAppData = System.getenv("LOCALAPPDATA");
        if (localAppData != null && !localAppData.isBlank()) {
            return Paths.get(localAppData, "AIVoice", "bridge", "config.json");
        }
        return Paths.get(System.getProperty("user.home"), ".aivoice", "bridge", "config.json");
    }

    public static BridgeFileConfig load(ObjectMapper objectMapper) {
        Path path = configPath();
        if (!Files.isRegularFile(path)) {
            return null;
        }
        try {
            return objectMapper.readValue(path.toFile(), BridgeFileConfig.class);
        } catch (IOException e) {
            log.warn("Failed to read bridge config file {}: {}", path, e.getMessage());
            return null;
        }
    }
}

package com.cloudzao.aivoice.bridge.config;

import org.springframework.core.env.Environment;
import org.springframework.util.StringUtils;

public final class BridgePropertyResolver {

    private BridgePropertyResolver() {
    }

    public static String resolve(Environment env, String envKey, String fileValue, String defaultValue) {
        String fromEnv = env.getProperty(envKey);
        if (StringUtils.hasText(fromEnv)) {
            return fromEnv.trim();
        }
        if (StringUtils.hasText(fileValue)) {
            return fileValue.trim();
        }
        return defaultValue;
    }
}

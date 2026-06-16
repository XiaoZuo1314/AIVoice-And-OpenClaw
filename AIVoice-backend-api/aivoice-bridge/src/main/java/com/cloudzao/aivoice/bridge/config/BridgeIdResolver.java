package com.cloudzao.aivoice.bridge.config;

import org.springframework.util.StringUtils;

import java.net.NetworkInterface;
import java.util.Enumeration;

/**
 * 根据本机 MAC 生成 bridgeId：hw-{12位小写十六进制}。
 */
public final class BridgeIdResolver {

    private BridgeIdResolver() {
    }

    public static String resolveBridgeId() {
        String override = System.getenv("AIVOICE_DEVICE_MAC");
        if (StringUtils.hasText(override)) {
            return normalizeMacToBridgeId(override.trim());
        }
        try {
            Enumeration<NetworkInterface> interfaces = NetworkInterface.getNetworkInterfaces();
            while (interfaces.hasMoreElements()) {
                NetworkInterface nic = interfaces.nextElement();
                if (nic == null || nic.isLoopback() || !nic.isUp()) {
                    continue;
                }
                byte[] mac = nic.getHardwareAddress();
                if (mac == null || mac.length == 0) {
                    continue;
                }
                return "hw-" + formatMac(mac);
            }
        } catch (Exception ignored) {
            // fall through
        }
        throw new IllegalStateException("Unable to resolve device MAC for bridgeId");
    }

    public static String normalizeMacToBridgeId(String mac) {
        String hex = mac.replaceAll("[^0-9A-Fa-f]", "").toLowerCase();
        if (hex.length() != 12) {
            throw new IllegalArgumentException("MAC must contain 12 hex digits: " + mac);
        }
        return "hw-" + hex;
    }

    private static String formatMac(byte[] mac) {
        StringBuilder sb = new StringBuilder();
        for (byte b : mac) {
            sb.append(String.format("%02x", b));
        }
        return sb.toString();
    }
}

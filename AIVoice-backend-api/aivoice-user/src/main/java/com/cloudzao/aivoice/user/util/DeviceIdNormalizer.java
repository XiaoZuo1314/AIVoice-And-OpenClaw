package com.cloudzao.aivoice.user.util;

/**
 * 将硬件 MAC 规范化为 AIVoice 对外 deviceId：{@code SN-{12位大写HEX}}。
 */
public final class DeviceIdNormalizer {

    private static final String DEVICE_ID_PREFIX = "SN-";

    private DeviceIdNormalizer() {
    }

    public static String macToDeviceId(String mac) {
        String hex = mac.replaceAll("[^0-9A-Fa-f]", "").toUpperCase();
        if (hex.length() != 12) {
            throw new IllegalArgumentException("INVALID_MAC: MAC must contain 12 hex digits");
        }
        return DEVICE_ID_PREFIX + hex;
    }

    /**
     * 将 12 位 hex 格式化为 {@code AA:BB:CC:DD:EE:FF} 展示用 MAC。
     */
    public static String formatMacForDisplay(String mac) {
        String hex = mac.replaceAll("[^0-9A-Fa-f]", "").toUpperCase();
        if (hex.length() != 12) {
            throw new IllegalArgumentException("INVALID_MAC: MAC must contain 12 hex digits");
        }
        return String.format("%s:%s:%s:%s:%s:%s",
                hex.substring(0, 2),
                hex.substring(2, 4),
                hex.substring(4, 6),
                hex.substring(6, 8),
                hex.substring(8, 10),
                hex.substring(10, 12));
    }
}

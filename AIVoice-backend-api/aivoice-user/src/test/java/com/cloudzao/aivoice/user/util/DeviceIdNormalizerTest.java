package com.cloudzao.aivoice.user.util;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DeviceIdNormalizerTest {

    @ParameterizedTest
    @CsvSource({
            "AA:BB:CC:DD:EE:FF, SN-AABBCCDDEEFF",
            "aa-bb-cc-dd-ee-ff, SN-AABBCCDDEEFF",
            "aabbccddeeff, SN-AABBCCDDEEFF",
            "AA BB CC DD EE FF, SN-AABBCCDDEEFF"
    })
    void macToDeviceId_normalizesVariousFormats(String input, String expected) {
        assertThat(DeviceIdNormalizer.macToDeviceId(input)).isEqualTo(expected);
    }

    @Test
    void formatMacForDisplay_returnsColonSeparatedUppercase() {
        assertThat(DeviceIdNormalizer.formatMacForDisplay("aabbccddeeff"))
                .isEqualTo("AA:BB:CC:DD:EE:FF");
    }

    @Test
    void macToDeviceId_rejectsTooShort() {
        assertThatThrownBy(() -> DeviceIdNormalizer.macToDeviceId("AA:BB:CC"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("INVALID_MAC");
    }

    @Test
    void macToDeviceId_rejectsNonHex() {
        assertThatThrownBy(() -> DeviceIdNormalizer.macToDeviceId("GG:HH:II:JJ:KK:LL"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("INVALID_MAC");
    }
}

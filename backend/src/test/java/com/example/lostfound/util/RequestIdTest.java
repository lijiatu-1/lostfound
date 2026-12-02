package com.example.lostfound.util;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RequestIdTest {
    @Test
    void acceptsPositiveIntegersWithoutChangingTheirValue() {
        for (Object value : List.of((byte) 1, (short) 1, 1, 1L, BigInteger.ONE)) {
            assertThat(RequestId.fromNumber(value, "itemId")).isEqualTo(1);
        }
        assertThat(RequestId.fromNumber(Long.MAX_VALUE, "itemId")).isEqualTo(Long.MAX_VALUE);
        assertThat(RequestId.fromNumberOrString("9223372036854775807", "assetId")).isEqualTo(Long.MAX_VALUE);
        assertThat(RequestId.fromNumberOrString("0001", "assetId")).isEqualTo(1);
        assertThat(RequestId.fromNumberOrString(7, "assetId")).isEqualTo(7);
        assertThatThrownBy(() -> RequestId.fromNumber("1", "itemId")).isInstanceOf(IllegalArgumentException.class);
    }

    static Stream<Object> invalidIds() {
        return Stream.of(null, 0, -1L, Long.MIN_VALUE, 1.5, 1.0, Float.NaN, Double.POSITIVE_INFINITY,
                new BigDecimal("1.5"), new BigDecimal("1"), BigInteger.ONE.shiftLeft(64).add(BigInteger.ONE),
                true, List.of(1), Map.of("id", 1), "", "0", "-1", "+1", " 1 ", "1.0", "1e0",
                "9223372036854775808", "18446744073709551617");
    }

    @ParameterizedTest
    @MethodSource("invalidIds")
    void rejectsMalformedIdsWithoutEchoingTheValue(Object value) {
        assertThatThrownBy(() -> RequestId.fromNumberOrString(value, "assetId"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("assetId 必须为有效正整数 ID");
    }
}

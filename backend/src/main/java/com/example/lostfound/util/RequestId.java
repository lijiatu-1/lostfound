package com.example.lostfound.util;

import java.math.BigInteger;

/** Parse signed-64-bit positive IDs without decimal truncation or integer overflow. */
public final class RequestId {
    private RequestId() {}

    public static long fromNumber(Object value, String field) {
        long id;
        try {
            if (value instanceof Byte || value instanceof Short || value instanceof Integer || value instanceof Long) {
                id = ((Number) value).longValue();
            } else if (value instanceof BigInteger integer) {
                id = integer.longValueExact();
            } else {
                throw invalid(field);
            }
        } catch (ArithmeticException e) {
            throw invalid(field);
        }
        if (id <= 0) throw invalid(field);
        return id;
    }

    public static long fromNumberOrString(Object value, String field) {
        if (!(value instanceof String text)) return fromNumber(value, field);
        if (!text.matches("[0-9]{1,19}")) throw invalid(field);
        try {
            long id = Long.parseLong(text);
            if (id <= 0) throw invalid(field);
            return id;
        } catch (NumberFormatException e) {
            throw invalid(field);
        }
    }

    private static IllegalArgumentException invalid(String field) {
        return new IllegalArgumentException(field + " 必须为有效正整数 ID");
    }
}

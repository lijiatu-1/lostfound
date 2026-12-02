package com.example.lostfound.util;

import java.util.regex.Pattern;

/** Masks legacy phone numbers before text leaves the notification or conversation APIs. */
public final class ContactRedaction {
    private static final Pattern PHONE_NUMBER =
            Pattern.compile("(?<![0-9])1[3-9](?:[\\s-]?[0-9]){9}(?![0-9])");

    private ContactRedaction() {
    }

    public static String maskPhone(String value) {
        return value == null ? null : PHONE_NUMBER.matcher(value).replaceAll("[已隐藏联系方式]");
    }
}

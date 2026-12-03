package com.example.lostfound.util;

import java.net.URI;
import java.util.Locale;
import java.util.Set;

/**
 * The only upstream endpoints the application may contact for AI recognition.
 * A user-supplied or proxy URL is never accepted; only the official DashScope
 * OpenAI-compatible hosts and path are allowed.
 */
public final class QwenEndpoint {
    private static final Set<String> HOSTS = Set.of(
            "dashscope.aliyuncs.com", "dashscope-intl.aliyuncs.com");
    private static final String PATH = "/compatible-mode/v1";

    private QwenEndpoint() {
    }

    public static String completionsEndpoint(String baseUrl) {
        return normalizedBaseUrl(baseUrl) + "/chat/completions";
    }

    public static String normalizedBaseUrl(String baseUrl) {
        if (baseUrl == null) throw invalid();
        URI uri;
        try {
            uri = URI.create(baseUrl.strip());
        } catch (IllegalArgumentException e) {
            throw invalid();
        }
        String host = uri.getHost();
        if (!"https".equalsIgnoreCase(uri.getScheme()) || host == null
                || uri.getUserInfo() != null || uri.getRawQuery() != null || uri.getRawFragment() != null
                || (uri.getPort() != -1 && uri.getPort() != 443)) {
            throw invalid();
        }
        host = host.toLowerCase(Locale.ROOT);
        if (!HOSTS.contains(host)) throw invalid();
        String path = uri.getPath();
        if (!PATH.equals(path) && !(PATH + "/").equals(path)) throw invalid();
        return "https://" + host + PATH;
    }

    private static IllegalArgumentException invalid() {
        return new IllegalArgumentException(
                "QWEN_BASE_URL 必须为 DashScope HTTPS 兼容接口地址（dashscope.aliyuncs.com 或 dashscope-intl.aliyuncs.com 的 compatible-mode/v1）");
    }
}

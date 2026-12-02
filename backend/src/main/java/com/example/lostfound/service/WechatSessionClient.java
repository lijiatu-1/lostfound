package com.example.lostfound.service;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.util.UriComponentsBuilder;

import java.net.URI;

@Component
public class WechatSessionClient {

    private static final Logger log = LoggerFactory.getLogger(WechatSessionClient.class);
    private static final String SESSION_URL = "https://api.weixin.qq.com/sns/jscode2session";

    private final RestTemplate restTemplate;
    private final JsonMapper objectMapper;
    private final String appId;
    private final String appSecret;

    public WechatSessionClient(@Qualifier("wechatRestTemplate") RestTemplate restTemplate,
            JsonMapper objectMapper,
            @Value("${wechat.appid:}") String appId,
            @Value("${wechat.secret:}") String appSecret) {
        this.restTemplate = restTemplate;
        this.objectMapper = objectMapper;
        this.appId = appId;
        this.appSecret = appSecret;
    }

    public String exchangeCodeForOpenid(String code) {
        if (code == null || code.isBlank() || appId == null || appId.isBlank()
                || appSecret == null || appSecret.isBlank()) {
            return null;
        }

        try {
            URI uri = UriComponentsBuilder.fromUriString(SESSION_URL)
                    .queryParam("appid", "{appid}")
                    .queryParam("secret", "{secret}")
                    .queryParam("js_code", "{code}")
                    .queryParam("grant_type", "authorization_code")
                    .encode().buildAndExpand(appId, appSecret, code).toUri();
            String response = restTemplate.getForObject(uri, String.class);
            if (response == null || response.isBlank()) {
                return null;
            }

            JsonNode result = objectMapper.readTree(response);
            if (result == null || !result.isObject()) {
                return null;
            }
            JsonNode errorCode = result.get("errcode");
            if (errorCode != null && !errorCode.isNull() && errorCode.asInt(-1) != 0) {
                log.warn("微信 code 换会话失败，错误码 {}", errorCode.asInt(-1));
                return null;
            }
            JsonNode openid = result.get("openid");
            if (openid == null || !openid.isString() || openid.asString().isBlank()) {
                return null;
            }
            return openid.asString().trim();
        } catch (RestClientException | JacksonException | IllegalArgumentException e) {
            // HTTP 异常文本可能含 appSecret 的请求 URL，不能写入日志或返回给客户端。
            log.warn("微信登录请求或响应失败（{}）", e.getClass().getSimpleName());
            return null;
        }
    }
}

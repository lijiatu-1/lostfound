package com.example.lostfound.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.restclient.RestTemplateBuilder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestTemplate;

import java.time.Duration;

@Configuration
public class WechatClientConfig {

    @Bean("wechatRestTemplate")
    public RestTemplate wechatRestTemplate(RestTemplateBuilder builder,
            @Value("${wechat.connect-timeout:3s}") Duration connectTimeout,
            @Value("${wechat.read-timeout:5s}") Duration readTimeout) {
        if (connectTimeout.isZero() || connectTimeout.isNegative()
                || readTimeout.isZero() || readTimeout.isNegative()) {
            throw new IllegalArgumentException("微信接口超时必须大于零");
        }
        return builder.connectTimeout(connectTimeout)
                .readTimeout(readTimeout)
                .build();
    }
}

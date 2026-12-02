package com.example.lostfound.service;

import tools.jackson.databind.json.JsonMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestTemplate;

import java.io.IOException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

@ExtendWith(OutputCaptureExtension.class)
class WechatSessionClientTest {

    private MockRestServiceServer server;
    private WechatSessionClient client;

    @BeforeEach
    void setUp() {
        RestTemplate restTemplate = new RestTemplate();
        server = MockRestServiceServer.createServer(restTemplate);
        client = new WechatSessionClient(restTemplate, new JsonMapper(), "test-app-id", "test-secret");
    }

    @Test
    void parsesJsonAndEncodesLoginCode() {
        server.expect(request -> {
            assertThat(request.getURI().getScheme()).isEqualTo("https");
            assertThat(request.getURI().getHost()).isEqualTo("api.weixin.qq.com");
            assertThat(request.getURI().getRawQuery()).contains("js_code=code%2Bwith%20space");
        }).andRespond(withSuccess("{\"session_key\":\"ignored\",\"openid\" : \"  user-123  \"}",
                MediaType.APPLICATION_JSON));

        assertThat(client.exchangeCodeForOpenid("code+with space")).isEqualTo("user-123");
        server.verify();
    }

    @Test
    void rejectsWechatErrorAndMalformedJson() {
        server.expect(request -> {}).andRespond(withSuccess(
                "{\"errcode\":40029,\"errmsg\":\"invalid code\"}", MediaType.APPLICATION_JSON));
        server.expect(request -> {}).andRespond(withSuccess("{not-json", MediaType.APPLICATION_JSON));

        assertThat(client.exchangeCodeForOpenid("invalid-code")).isNull();
        assertThat(client.exchangeCodeForOpenid("malformed-response")).isNull();
        server.verify();
    }

    @Test
    void rejectsMissingOrNonTextOpenid() {
        server.expect(request -> {}).andRespond(withSuccess("{\"openid\":123}", MediaType.APPLICATION_JSON));

        assertThat(client.exchangeCodeForOpenid("valid-code")).isNull();
        server.verify();
    }

    @Test
    void transportFailureNeverLogsTheSecret(CapturedOutput output) {
        server.expect(request -> {}).andRespond(withException(
                new IOException("https://api.weixin.qq.com/sns/jscode2session?secret=test-secret")));

        assertThat(client.exchangeCodeForOpenid("valid-code")).isNull();
        assertThat(output.getAll()).doesNotContain("test-secret");
        server.verify();
    }

    @Test
    void missingConfigurationDoesNotCallWechat() {
        WechatSessionClient unconfigured = new WechatSessionClient(
                new RestTemplate(), new JsonMapper(), "", "");

        assertThat(unconfigured.exchangeCodeForOpenid("code")).isNull();
        server.verify();
    }
}

package com.example.lostfound.controller;

import com.example.lostfound.entity.MediaAsset;
import com.example.lostfound.service.AiUsageService;
import com.example.lostfound.service.MediaAssetService;
import com.example.lostfound.service.UserService;
import tools.jackson.databind.json.JsonMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestTemplate;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.io.IOException;
import java.net.SocketTimeoutException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

@ExtendWith(OutputCaptureExtension.class)
class AiControllerTest {
    private final MediaAssetService assets = mock(MediaAssetService.class);
    private final AiUsageService usage = mock(AiUsageService.class);
    private final UserService users = mock(UserService.class);
    private AiController controller = new AiController(assets, usage, users,
            new JsonMapper(), "test-key", "qwen3.7-flash",
            "https://dashscope.aliyuncs.com/compatible-mode/v1", true, 1024, 100);

    private MockRestServiceServer prepareOwnedImage() throws Exception {
        when(users.isAuthenticated(7L)).thenReturn(true);
        MediaAsset asset = new MediaAsset();
        asset.setId(9L);
        asset.setOwnerId(7L);
        asset.setPurpose(MediaAssetService.PURPOSE_ITEM);
        asset.setContentType("image/png");
        asset.setSizeBytes(3L);
        asset.setWidth(1);
        asset.setHeight(1);
        when(assets.requireOwnedAsset(7L, 9L, MediaAssetService.PURPOSE_ITEM)).thenReturn(asset);
        when(assets.readContent(asset)).thenReturn("png".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        return MockRestServiceServer.createServer((RestTemplate) ReflectionTestUtils.getField(controller, "restTemplate"));
    }

    private String resultResponse(Object content, String finishReason, String reasoning) throws Exception {
        JsonMapper mapper = new JsonMapper();
        Map<String, Object> message = new HashMap<>();
        message.put("content", content);
        if (reasoning != null) message.put("reasoning_content", reasoning);
        Map<String, Object> choice = new HashMap<>();
        choice.put("message", message);
        choice.put("finish_reason", finishReason);
        return mapper.writeValueAsString(Map.of("choices", List.of(choice)));
    }

    @Test
    void enabledRecognitionSendsOnlyOwnedImageAndRedactsPhoneInResult() throws Exception {
        MockRestServiceServer server = prepareOwnedImage();
        when(usage.tryConsume(7L)).thenReturn(true);
        String response = "{\"choices\":[{\"message\":{\"content\":\"{\\\"title\\\":\\\"黑色耳机\\\","
                + "\\\"description\\\":\\\"联系 138 0000 0000 领取\\\","
                + "\\\"category\\\":\\\"电子产品\\\"}\"}}]}";
        server.expect(requestTo("https://dashscope.aliyuncs.com/compatible-mode/v1/chat/completions"))
                .andExpect(method(org.springframework.http.HttpMethod.POST))
                .andExpect(header("Authorization", "Bearer test-key"))
                .andExpect(jsonPath("$.model").value("qwen3.7-flash"))
                .andExpect(jsonPath("$.enable_thinking").value(false))
                .andExpect(jsonPath("$.max_tokens").value(1024))
                .andExpect(jsonPath("$.messages[0].content[1].image_url.url")
                        .value("data:image/png;base64,cG5n"))
                .andRespond(withSuccess(response, MediaType.APPLICATION_JSON));

        var result = controller.recognize(7L, Map.of("assetId", 9));

        assertThat(result.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(((Map<?, ?>) result.getBody()).get("description"))
                .isEqualTo("联系 [号码已隐藏] 领取");
        server.verify();
    }

    @Test
    void redactsSeparatedStudentNumberAndRejectsUnexpectedCategory() throws Exception {
        MockRestServiceServer server = prepareOwnedImage();
        when(usage.tryConsume(7L)).thenReturn(true);
        String response = "{\"choices\":[{\"message\":{\"content\":\"{\\\"title\\\":\\\"校园卡\\\","
                + "\\\"description\\\":\\\"学号 2024-001-001，蓝色卡套\\\","
                + "\\\"category\\\":\\\"未知分类\\\"}\"}}]}";
        server.expect(requestTo("https://dashscope.aliyuncs.com/compatible-mode/v1/chat/completions"))
                .andRespond(withSuccess(response, MediaType.APPLICATION_JSON));

        var result = controller.recognize(7L, Map.of("assetId", 9));

        assertThat(result.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(((Map<?, ?>) result.getBody()).get("description"))
                .isEqualTo("学号 [号码已隐藏]，蓝色卡套");
        assertThat(((Map<?, ?>) result.getBody()).get("category")).isEqualTo("其他物品");
        server.verify();
    }

    @Test
    void exhaustedQuotaNeverSendsImageToProvider() throws Exception {
        MockRestServiceServer server = prepareOwnedImage();
        when(usage.tryConsume(7L)).thenReturn(false);

        var result = controller.recognize(7L, Map.of("assetId", 9));

        assertThat(result.getStatusCode()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
        server.verify();
    }

    @Test
    void providerFailureReturnsSafeErrorWithoutLeakingItsPayload() throws Exception {
        MockRestServiceServer server = prepareOwnedImage();
        when(usage.tryConsume(7L)).thenReturn(true);
        server.expect(requestTo("https://dashscope.aliyuncs.com/compatible-mode/v1/chat/completions"))
                .andRespond(withServerError().body("private provider response"));

        var result = controller.recognize(7L, Map.of("assetId", 9));

        assertThat(result.getStatusCode()).isEqualTo(HttpStatus.BAD_GATEWAY);
        assertThat(result.getBody().toString()).doesNotContain("private provider response");
        assertThat(((Map<?, ?>) result.getBody()).get("code")).isEqualTo("AI_PROVIDER_BUSY");
        server.verify();
    }

    @Test
    void providerDiagnosticsLogOnlyHttpStatusAndNeverPrivatePayloadOrHeaders(CapturedOutput output) throws Exception {
        for (HttpStatus status : new HttpStatus[]{HttpStatus.TOO_MANY_REQUESTS,
                HttpStatus.SERVICE_UNAVAILABLE, HttpStatus.UNAUTHORIZED}) {
            MockRestServiceServer server = prepareOwnedImage();
            when(usage.tryConsume(7L)).thenReturn(true);
            server.expect(requestTo("https://dashscope.aliyuncs.com/compatible-mode/v1/chat/completions"))
                    .andRespond(withStatus(status)
                            .header("X-Private-Provider", "private-header")
                            .body("private-image-data test-key private-provider-error"));

            var result = controller.recognize(7L, Map.of("assetId", 9));

            assertThat(result.getStatusCode()).isEqualTo(HttpStatus.BAD_GATEWAY);
            assertThat(output.getAll()).contains("AI provider request failed: httpStatus=" + status.value());
            assertThat(output.getAll()).doesNotContain("private-image-data", "test-key",
                    "private-provider-error", "private-header", "X-Private-Provider");
            assertThat(result.getBody().toString()).doesNotContain("private-", "test-key", "httpStatus");
            server.verify();
        }
        verify(usage, times(3)).tryConsume(7L);
    }

    @Test
    void dashScope429CodesHaveFixedSafeReasonsAndWhitelistedDiagnostics(CapturedOutput output) throws Exception {
        Map<String, String> expected = Map.ofEntries(
                Map.entry("limit_requests", "AI_PROVIDER_RATE_LIMITED"),
                Map.entry("Throttling.RateQuota", "AI_PROVIDER_RATE_LIMITED"),
                Map.entry("rate_limit_exceeded", "AI_PROVIDER_RATE_LIMITED"),
                Map.entry("insufficient_quota", "AI_PROVIDER_QUOTA_EXCEEDED"),
                Map.entry("Throttling.AllocationQuota", "AI_PROVIDER_QUOTA_EXCEEDED"),
                Map.entry("account_arrears", "AI_PROVIDER_QUOTA_EXCEEDED"),
                Map.entry("access_denied", "AI_PROVIDER_ACCOUNT_UNAVAILABLE"),
                Map.entry("permission_denied", "AI_PROVIDER_ACCOUNT_UNAVAILABLE"),
                Map.entry("unknown_provider_limit", "AI_PROVIDER_RESTRICTED"));
        for (var entry : expected.entrySet()) {
            MockRestServiceServer server = prepareOwnedImage();
            when(usage.tryConsume(7L)).thenReturn(true);
            server.expect(requestTo("https://dashscope.aliyuncs.com/compatible-mode/v1/chat/completions"))
                    .andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS).body("{\"error\":{\"code\":\""
                            + entry.getKey() + "\",\"message\":\"private-provider test-key\"}}"));
            var response = controller.recognize(7L, Map.of("assetId", 9));
            assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_GATEWAY);
            assertThat(((Map<?, ?>) response.getBody()).get("code")).isEqualTo(entry.getValue());
            assertThat(response.getBody().toString()).doesNotContain("private-provider", "test-key");
            String logged = "unknown_provider_limit".equals(entry.getKey())
                    ? "unknown" : entry.getKey().toLowerCase(java.util.Locale.ROOT);
            assertThat(output.getAll()).contains("httpStatus=429, providerCode=" + logged)
                    .doesNotContain("private-provider", "test-key");
            server.verify();
        }
        verify(usage, times(expected.size())).tryConsume(7L);
    }

    @Test
    void unknownMalformedOrOversizedProviderCodesAreNeverLoggedOrCopied(CapturedOutput output) throws Exception {
        for (String body : new String[]{"private-provider test-key", "null", "[]",
                "{\"error\":{\"code\":\"1302-private-token\"}}",
                "{\"error\":{\"code\":1302.5}}", "{\"error\":{\"code\":9999}}",
                "{\"error\":{\"code\":\"1302\",\"message\":\"" + "private-provider".repeat(400) + "\"}}"}) {
            MockRestServiceServer server = prepareOwnedImage();
            when(usage.tryConsume(7L)).thenReturn(true);
            server.expect(requestTo("https://dashscope.aliyuncs.com/compatible-mode/v1/chat/completions"))
                    .andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS).body(body));
            var response = controller.recognize(7L, Map.of("assetId", 9));
            assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_GATEWAY);
            assertThat(((Map<?, ?>) response.getBody()).get("code")).isEqualTo("AI_PROVIDER_RESTRICTED");
            assertThat(response.getBody().toString()).doesNotContain("private-provider", "test-key", "private-token");
            assertThat(output.getAll()).contains("providerCode=unknown")
                    .doesNotContain("private-provider", "test-key", "private-token");
            server.verify();
        }
    }

    @Test
    void providerCodesAreNormalizedStringsAndUnknownNumericCodesStayRestricted() throws Exception {
        for (String body : new String[]{
                "{\"error\":{\"code\":\"LIMIT_REQUESTS\"}}",
                "{\"error\":{\"code\":\"Throttling.RateQuota\"}}"}) {
            MockRestServiceServer server = prepareOwnedImage();
            when(usage.tryConsume(7L)).thenReturn(true);
            server.expect(requestTo("https://dashscope.aliyuncs.com/compatible-mode/v1/chat/completions"))
                    .andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS).body(body));
            var response = controller.recognize(7L, Map.of("assetId", 9));
            assertThat(((Map<?, ?>) response.getBody()).get("code")).isEqualTo("AI_PROVIDER_RATE_LIMITED");
            server.verify();
        }
        for (String body : new String[]{"{\"error\":{\"code\":\"1302\"}}",
                "{\"error\":{\"code\":1302}}"}) {
            MockRestServiceServer server = prepareOwnedImage();
            when(usage.tryConsume(7L)).thenReturn(true);
            server.expect(requestTo("https://dashscope.aliyuncs.com/compatible-mode/v1/chat/completions"))
                    .andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS).body(body));
            var response = controller.recognize(7L, Map.of("assetId", 9));
            assertThat(((Map<?, ?>) response.getBody()).get("code")).isEqualTo("AI_PROVIDER_RESTRICTED");
            server.verify();
        }
    }

    @Test
    void dataInspectionAndProviderAuthFailuresHaveFixedSafeMessages() throws Exception {
        record Case(HttpStatus status, String body, String expectedCode, String messagePart) { }
        for (Case test : new Case[]{
                new Case(HttpStatus.BAD_REQUEST,
                        "{\"error\":{\"code\":\"DataInspectionFailed\",\"message\":\"private-provider\"}}",
                        "AI_RECOGNITION_FAILED", "内容审核"),
                new Case(HttpStatus.BAD_REQUEST,
                        "{\"error\":{\"code\":\"data_inspection_failed\",\"message\":\"private-provider\"}}",
                        "AI_RECOGNITION_FAILED", "内容审核"),
                new Case(HttpStatus.BAD_REQUEST,
                        "{\"error\":{\"code\":\"invalid_parameter_error\",\"message\":\"private-provider\"}}",
                        "AI_PROVIDER_REJECTED", "API Key"),
                new Case(HttpStatus.UNAUTHORIZED,
                        "{\"error\":{\"code\":\"invalid_api_key\",\"message\":\"private-provider\"}}",
                        "AI_PROVIDER_REJECTED", "API Key"),
                new Case(HttpStatus.FORBIDDEN,
                        "{\"error\":{\"code\":\"access_denied\",\"message\":\"private-provider\"}}",
                        "AI_PROVIDER_REJECTED", "模型权限"),
                new Case(HttpStatus.NOT_FOUND,
                        "{\"error\":{\"code\":\"model_not_found\",\"message\":\"private-provider\"}}",
                        "AI_PROVIDER_REJECTED", "模型权限"),
                new Case(HttpStatus.INTERNAL_SERVER_ERROR,
                        "{\"error\":{\"code\":\"internal_error\",\"message\":\"private-provider\"}}",
                        "AI_PROVIDER_BUSY", "繁忙")}) {
            MockRestServiceServer server = prepareOwnedImage();
            when(usage.tryConsume(7L)).thenReturn(true);
            server.expect(requestTo("https://dashscope.aliyuncs.com/compatible-mode/v1/chat/completions"))
                    .andRespond(withStatus(test.status()).body(test.body()));
            var response = controller.recognize(7L, Map.of("assetId", 9));
            assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_GATEWAY);
            Map<?, ?> body = (Map<?, ?>) response.getBody();
            assertThat(body.get("code")).isEqualTo(test.expectedCode());
            assertThat(body.get("message").toString()).contains(test.messagePart())
                    .doesNotContain("private-provider");
            server.verify();
        }
        verify(usage, times(7)).tryConsume(7L);
    }

    @Test
    void providerTimeoutAndConnectionFailureHaveDifferentSafeCodesWithoutAutomaticRetry() throws Exception {
        IOException[] failures = { new SocketTimeoutException("private-timeout test-key"),
                new IOException("private-transport test-key") };
        String[] codes = { "AI_PROVIDER_TIMEOUT", "AI_PROVIDER_UNAVAILABLE" };
        for (int i = 0; i < failures.length; i++) {
            MockRestServiceServer server = prepareOwnedImage();
            when(usage.tryConsume(7L)).thenReturn(true);
            server.expect(requestTo("https://dashscope.aliyuncs.com/compatible-mode/v1/chat/completions"))
                    .andRespond(withException(failures[i]));
            var response = controller.recognize(7L, Map.of("assetId", 9));
            assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_GATEWAY);
            Map<?, ?> body = (Map<?, ?>) response.getBody();
            assertThat(body.get("code")).isEqualTo(codes[i]);
            assertThat(body.get("success")).isEqualTo(false);
            assertThat(body.toString()).doesNotContain("private-", "test-key");
            server.verify();
        }
        verify(usage, times(2)).tryConsume(7L);
    }

    @Test
    void upstreamQuotaAndHttpErrorsNeverMasqueradeAsLocalDailyQuotaOrLoginExpiry() throws Exception {
        for (HttpStatus status : new HttpStatus[]{HttpStatus.UNAUTHORIZED, HttpStatus.FORBIDDEN,
                HttpStatus.BAD_REQUEST, HttpStatus.NOT_FOUND, HttpStatus.TOO_MANY_REQUESTS,
                HttpStatus.INTERNAL_SERVER_ERROR, HttpStatus.SERVICE_UNAVAILABLE}) {
            MockRestServiceServer server = prepareOwnedImage();
            when(usage.tryConsume(7L)).thenReturn(true);
            server.expect(requestTo("https://dashscope.aliyuncs.com/compatible-mode/v1/chat/completions"))
                    .andRespond(withStatus(status).body("private-response test-key"));
            var response = controller.recognize(7L, Map.of("assetId", 9));
            assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_GATEWAY);
            Map<?, ?> body = (Map<?, ?>) response.getBody();
            assertThat(body.get("code")).isEqualTo(status == HttpStatus.TOO_MANY_REQUESTS ? "AI_PROVIDER_RESTRICTED"
                    : status.is5xxServerError() ? "AI_PROVIDER_BUSY" : "AI_PROVIDER_REJECTED");
            assertThat(body.toString()).doesNotContain("private-response", "test-key");
            server.verify();
        }
        verify(usage, times(7)).tryConsume(7L);
    }

    @Test
    void malformedAndEmptyProviderResultsHaveSafeFormatErrorInsteadOfFalseSuccess() throws Exception {
        for (String value : new String[]{"not JSON private-data", "null", "{\"choices\":[]}",
                "{\"choices\":[{\"message\":{\"content\":\"{}\"}}]}"}) {
            MockRestServiceServer server = prepareOwnedImage();
            when(usage.tryConsume(7L)).thenReturn(true);
            server.expect(requestTo("https://dashscope.aliyuncs.com/compatible-mode/v1/chat/completions"))
                    .andRespond(withSuccess(value, MediaType.APPLICATION_JSON));
            var response = controller.recognize(7L, Map.of("assetId", 9));
            assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_GATEWAY);
            Map<?, ?> body = (Map<?, ?>) response.getBody();
            assertThat(body.get("code")).isEqualTo("AI_RESULT_INVALID");
            assertThat(body.get("success")).isEqualTo(false);
            assertThat(body.toString()).doesNotContain("private-data");
            server.verify();
        }
        verify(usage, times(4)).tryConsume(7L);
    }

    @Test
    void resultParserAcceptsStringArrayAndFencesAndKeepsInvalidSeparateFromIncomplete(CapturedOutput output)
            throws Exception {
        String json = "{\"title\":\"蓝色水杯\",\"description\":\"蓝色水杯，带杯盖\",\"category\":\"生活用品\"}";
        record Case(Object content, String finishReason, String reasoning,
                    String expectedCode) { }
        Case[] cases = {
                new Case(json, "stop", null, null),
                new Case(List.of(Map.of("type", "text", "text", json)), "stop", null, null),
                new Case("```json\n" + json + "\n```", "stop", null, null),
                new Case("", "stop", null, "AI_RESULT_INCOMPLETE"),
                new Case("", "stop", "thinking only", "AI_RESULT_INCOMPLETE"),
                new Case("{\"title\":\"蓝色水杯\"", "length", "thinking only", "AI_RESULT_INCOMPLETE"),
                new Case("{\"title\":\"蓝色水杯\"", "stop", null, "AI_RESULT_INVALID")
        };
        for (Case test : cases) {
            MockRestServiceServer server = prepareOwnedImage();
            when(usage.tryConsume(7L)).thenReturn(true);
            server.expect(requestTo("https://dashscope.aliyuncs.com/compatible-mode/v1/chat/completions"))
                    .andRespond(withSuccess(resultResponse(test.content(), test.finishReason(), test.reasoning()),
                            MediaType.APPLICATION_JSON));
            var response = controller.recognize(7L, Map.of("assetId", 9));
            if (test.expectedCode() == null) {
                assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
                assertThat(((Map<?, ?>) response.getBody()).get("title")).isEqualTo("蓝色水杯");
            } else {
                assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_GATEWAY);
                assertThat(((Map<?, ?>) response.getBody()).get("code")).isEqualTo(test.expectedCode());
                assertThat(response.getBody().toString()).doesNotContain("蓝色水杯", "thinking only", "test-key");
            }
            server.verify();
        }
        verify(usage, times(cases.length)).tryConsume(7L);
        assertThat(output.getAll()).contains("AI result parse failed: code=AI_RESULT_INCOMPLETE",
                        "contentKind=string", "finishReason=length")
                .doesNotContain("蓝色水杯", "thinking only", "test-key");
    }

    @Test
    void configuredModelChangesTheRequestButNeverTheProviderEndpoint() throws Exception {
        controller = new AiController(assets, usage, users, new JsonMapper(),
                "test-key", "qwen3.7-flash-2026-07-15",
                "https://dashscope-intl.aliyuncs.com/compatible-mode/v1", true, 1024, 100);
        MockRestServiceServer server = prepareOwnedImage();
        when(usage.tryConsume(7L)).thenReturn(true);
        server.expect(requestTo("https://dashscope-intl.aliyuncs.com/compatible-mode/v1/chat/completions"))
                .andExpect(jsonPath("$.model").value("qwen3.7-flash-2026-07-15"))
                .andRespond(withServerError());

        assertThat(controller.recognize(7L, Map.of("assetId", 9)).getStatusCode())
                .isEqualTo(HttpStatus.BAD_GATEWAY);
        server.verify();
    }

    @Test
    void invalidModelConfigurationFailsBeforeAnImageCanBeSent() {
        for (String invalid : new String[]{"", "https://another-provider.invalid/model", "model\nname",
                " model ", "x".repeat(81)}) {
            assertThatThrownBy(() -> new AiController(assets, usage, users, new JsonMapper(),
                    "test-key", invalid, "https://dashscope.aliyuncs.com/compatible-mode/v1",
                    true, 1024, 100)).isInstanceOf(IllegalArgumentException.class);
        }
        verifyNoInteractions(assets, usage, users);
    }

    @Test
    void onlyOfficialDashScopeHttpsCompatibleEndpointsAreAccepted() {
        for (String valid : new String[]{
                "https://dashscope.aliyuncs.com/compatible-mode/v1",
                "https://dashscope.aliyuncs.com/compatible-mode/v1/",
                "https://dashscope-intl.aliyuncs.com:443/compatible-mode/v1",
                " https://dashscope.aliyuncs.com/compatible-mode/v1 "}) {
            assertThatCode(() -> new AiController(assets, usage, users, new JsonMapper(),
                    "test-key", "qwen3.7-flash", valid, true, 1024, 100))
                    .doesNotThrowAnyException();
        }
        for (String invalid : new String[]{
                "http://dashscope.aliyuncs.com/compatible-mode/v1",
                "https://evil.example/compatible-mode/v1",
                "https://dashscope.aliyuncs.com.evil.example/compatible-mode/v1",
                "https://dashscope.aliyuncs.com/api/v1",
                "https://dashscope.aliyuncs.com/compatible-mode/v1?proxy=1",
                "https://user:pass@dashscope.aliyuncs.com/compatible-mode/v1",
                "https://dashscope.aliyuncs.com:8443/compatible-mode/v1",
                "https://dashscope.aliyuncs.com/compatible-mode/v1#fragment",
                "not-a-url"}) {
            assertThatThrownBy(() -> new AiController(assets, usage, users, new JsonMapper(),
                    "test-key", "qwen3.7-flash", invalid, true, 1024, 100))
                    .isInstanceOf(IllegalArgumentException.class);
        }
        verifyNoInteractions(assets, usage, users);
    }
}

package com.example.lostfound;

import com.example.lostfound.controller.AiController;
import com.example.lostfound.entity.User;
import com.example.lostfound.mapper.UserMapper;
import com.example.lostfound.util.JwtUtil;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.TestRestTemplate;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureTestRestTemplate;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.client.ExpectedCount;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.web.client.RestTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.net.SocketTimeoutException;
import java.net.http.HttpClient;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import javax.imageio.ImageIO;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

/** Real inbound HTTP, JWT, uploads and MySQL; only provider transport is simulated. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"ai.enabled=true", "ai.daily-limit=5", "qwen.model=qwen3.7-flash",
                "qwen.base-url=https://dashscope.aliyuncs.com/compatible-mode/v1",
                "spring.flyway.baseline-on-migrate=false"})
@ActiveProfiles("prod")
@AutoConfigureTestRestTemplate
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@Testcontainers
@Timeout(120)
class AiHttpIntegrationTest {
    @Container
    static final MySQLContainer MYSQL = new MySQLContainer("mysql:8.0")
            .withPassword(UUID.randomUUID().toString());
    private static final String SIGNING_SECRET = UUID.randomUUID() + UUID.randomUUID().toString();
    private static final String PROVIDER_KEY = "test-only-" + UUID.randomUUID();
    private static final String ENDPOINT = "https://dashscope.aliyuncs.com/compatible-mode/v1/chat/completions";
    private static final String MEDIA_ROOT = Path.of(System.getProperty("java.io.tmpdir"),
            "lostfound-ai-http-" + UUID.randomUUID()).toAbsolutePath().toString();

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry properties) {
        properties.add("spring.datasource.url", MYSQL::getJdbcUrl);
        properties.add("spring.datasource.username", MYSQL::getUsername);
        properties.add("spring.datasource.password", MYSQL::getPassword);
        properties.add("jwt.secret", () -> SIGNING_SECRET);
        properties.add("wechat.appid", () -> "test-only-app-id");
        properties.add("wechat.secret", () -> "test-only-app-secret");
        properties.add("qwen.api-key", () -> PROVIDER_KEY);
        properties.add("app.public-api-base-url", () -> "https://api.school.edu/api");
        properties.add("media.upload-dir", () -> MEDIA_ROOT);
    }

    @Autowired TestRestTemplate http;
    @Autowired AiController ai;
    @Autowired UserMapper users;
    @Autowired JwtUtil jwt;
    @Autowired JdbcTemplate jdbc;
    MockRestServiceServer provider;
    byte[] image;

    @BeforeEach
    void isolateProviderAndBoundHttpTimeouts() throws Exception {
        // Every outbound request is intercepted, including unexpected requests.
        // No real credentials, photo, remote download or provider call is used.
        provider = MockRestServiceServer.createServer(
                (RestTemplate) ReflectionTestUtils.getField(ai, "restTemplate"));
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(2)).build());
        factory.setReadTimeout(Duration.ofSeconds(5));
        http.getRestTemplate().setRequestFactory(factory);
        try (ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            assertThat(ImageIO.write(new BufferedImage(2, 2, BufferedImage.TYPE_INT_RGB), "png", output))
                    .isTrue();
            image = output.toByteArray();
        }
    }

    @AfterEach
    void verifyProviderRequests() {
        provider.verify();
    }

    @Test
    void ownedUploadUsesFixedProviderContractAndSixthHttpRequestIsRejected() throws Exception {
        User owner = user("authorized");
        long asset = upload(owner, "item");
        provider.expect(ExpectedCount.times(5), requestTo(ENDPOINT))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("Authorization", "Bearer " + PROVIDER_KEY))
                .andExpect(jsonPath("$.model").value("qwen3.7-flash"))
                .andExpect(jsonPath("$.enable_thinking").value(false))
                .andExpect(jsonPath("$.max_tokens").value(1024))
                .andExpect(jsonPath("$.messages[0].content[1].image_url.url")
                        .value("data:image/png;base64," + Base64.getEncoder().encodeToString(image)))
                .andRespond(withSuccess(result(), MediaType.APPLICATION_JSON));
        for (int attempt = 0; attempt < 5; attempt++) {
            JsonNode response = recognize(owner, Map.of("assetId", String.valueOf(asset)), 200);
            assertThat(response.path("success").asBoolean()).isTrue();
            assertThat(response.path("title").asString()).isEqualTo("蓝色水杯");
            assertThat(response.path("description").asString())
                    .isEqualTo("蓝色水杯，号码[号码已隐藏]");
            assertThat(response.path("category").asString()).isEqualTo("生活用品");
        }
        JsonNode limited = recognize(owner, Map.of("assetId", asset), 429);
        assertThat(limited.path("success").asBoolean()).isFalse();
        assertThat(limited.path("message").asString()).contains("次数已用完");
        assertThat(usage(owner)).isEqualTo(5);
    }

    @Test
    void concurrentHttpRequestsNeverTransmitMoreThanFiveImages() throws Exception {
        User owner = user("authorized");
        long asset = upload(owner, "item");
        provider.expect(ExpectedCount.times(5), requestTo(ENDPOINT))
                .andRespond(withSuccess(result(), MediaType.APPLICATION_JSON));
        var workers = Executors.newFixedThreadPool(8);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Integer>> pending = new ArrayList<>();
        try {
            for (int request = 0; request < 8; request++) {
                pending.add(workers.submit(() -> {
                    start.await();
                    return request(owner, Map.of("assetId", asset)).getStatusCode().value();
                }));
            }
            start.countDown();
            List<Integer> statuses = new ArrayList<>();
            for (Future<Integer> response : pending) statuses.add(response.get(20, TimeUnit.SECONDS));
            assertThat(statuses).containsOnly(200, 429);
            assertThat(statuses.stream().filter(status -> status == 200).count()).isEqualTo(5);
            assertThat(statuses.stream().filter(status -> status == 429).count()).isEqualTo(3);
        } finally {
            workers.shutdownNow();
            assertThat(workers.awaitTermination(10, TimeUnit.SECONDS)).isTrue();
        }
        assertThat(usage(owner)).isEqualTo(5);
    }

    @Test
    void invalidIdentityOwnershipPurposeAndUrlDoNotConsumeQuotaOrCallProvider() {
        User owner = user("authorized");
        User stranger = user("authorized");
        User unverified = user("unauthorized");
        long item = upload(owner, "item");
        long card = upload(owner, "certification");
        recognize(null, Map.of("assetId", item), 401);
        recognize(unverified, Map.of("assetId", item), 403);
        recognize(stranger, Map.of("assetId", item), 400);
        recognize(owner, Map.of("assetId", card), 400);
        recognize(owner, Map.of("imageUrl", "https://untrusted.invalid/photo.png"), 400);
        recognize(owner, Map.of("assetId", item, "model", "client-model"), 400);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM ai_usage WHERE user_id IN (?, ?, ?)",
                Integer.class, owner.getId(), stranger.getId(), unverified.getId())).isZero();
    }

    @Test
    void providerErrorTimeoutAndMalformedOutputAreSafeAndChargeAttemptedCalls() {
        User owner = user("authorized");
        long asset = upload(owner, "item");
        provider.expect(requestTo(ENDPOINT))
                .andRespond(withUnauthorizedRequest().body("private-provider-body " + PROVIDER_KEY));
        provider.expect(requestTo(ENDPOINT))
                .andRespond(withException(new SocketTimeoutException("private-provider-timeout")));
        provider.expect(requestTo(ENDPOINT))
                .andRespond(withSuccess("not provider JSON", MediaType.APPLICATION_JSON));
        provider.expect(requestTo(ENDPOINT))
                .andRespond(withStatus(org.springframework.http.HttpStatus.TOO_MANY_REQUESTS)
                        .body("{\"error\":{\"code\":\"limit_requests\",\"message\":\"private-provider-quota " + PROVIDER_KEY + "\"}}"));
        provider.expect(requestTo(ENDPOINT))
                .andRespond(withException(new java.io.IOException("private-provider-network " + PROVIDER_KEY)));
        String[] codes = {"AI_PROVIDER_REJECTED", "AI_PROVIDER_TIMEOUT", "AI_RESULT_INVALID",
                "AI_PROVIDER_RATE_LIMITED", "AI_PROVIDER_UNAVAILABLE"};
        for (int attempt = 0; attempt < codes.length; attempt++) {
            JsonNode failure = recognize(owner, Map.of("assetId", asset), 502);
            assertThat(failure.path("success").asBoolean()).isFalse();
            assertThat(failure.path("code").asString()).isEqualTo(codes[attempt]);
            assertThat(failure.path("message").asString()).isNotBlank();
            assertThat(failure.toString()).doesNotContain(PROVIDER_KEY, "private-provider", "not provider JSON");
        }
        assertThat(usage(owner)).isEqualTo(5);
        recognize(owner, Map.of("assetId", asset), 429);
        assertThat(usage(owner)).isEqualTo(5);
    }

    @Test
    void upstreamRestrictionsStayDistinctFromTheUsersDailyLimitOverHttp() {
        User owner = user("authorized");
        long asset = upload(owner, "item");
        String[][] cases = {{"limit_requests", "AI_PROVIDER_RATE_LIMITED"},
                {"insufficient_quota", "AI_PROVIDER_QUOTA_EXCEEDED"},
                {"Throttling.AllocationQuota", "AI_PROVIDER_QUOTA_EXCEEDED"},
                {"access_denied", "AI_PROVIDER_ACCOUNT_UNAVAILABLE"},
                {"unknown_provider_limit", "AI_PROVIDER_RESTRICTED"}};
        for (String[] entry : cases) {
            provider.expect(requestTo(ENDPOINT))
                    .andRespond(withStatus(org.springframework.http.HttpStatus.TOO_MANY_REQUESTS)
                            .body("{\"error\":{\"code\":\"" + entry[0] + "\",\"message\":\"private-body " + PROVIDER_KEY + "\"}}"));
        }
        for (int attempt = 0; attempt < cases.length; attempt++) {
            JsonNode failure = recognize(owner, Map.of("assetId", asset), 502);
            assertThat(failure.path("code").asString()).isEqualTo(cases[attempt][1]);
            assertThat(failure.toString()).doesNotContain(PROVIDER_KEY, "private-body", "AI_DAILY_LIMIT_REACHED");
            assertThat(usage(owner)).isEqualTo(attempt + 1);
        }
        JsonNode localLimit = recognize(owner, Map.of("assetId", asset), 429);
        assertThat(localLimit.path("code").asString()).isEqualTo("AI_DAILY_LIMIT_REACHED");
        assertThat(usage(owner)).isEqualTo(5);
    }

    @Test
    void dataInspectionOverRealHttpIsSafeAndChargesOneAttempt() {
        User owner = user("authorized");
        long asset = upload(owner, "item");
        provider.expect(requestTo(ENDPOINT))
                .andRespond(withStatus(org.springframework.http.HttpStatus.BAD_REQUEST)
                        .body("{\"error\":{\"code\":\"DataInspectionFailed\",\"message\":\"private-body "
                                + PROVIDER_KEY + "\"}}"));
        JsonNode failure = recognize(owner, Map.of("assetId", asset), 502);
        assertThat(failure.path("code").asString()).isEqualTo("AI_RECOGNITION_FAILED");
        assertThat(failure.path("message").asString()).contains("内容审核");
        assertThat(failure.toString()).doesNotContain(PROVIDER_KEY, "private-body");
        assertThat(usage(owner)).isEqualTo(1);
    }

    @Test
    void uploadPublicContentDatabaseAndAiAllUseSanitizedBytes() throws Exception {
        User owner = user("authorized");
        byte[] clean = image.clone();
        image = pngWithPrivateMetadata(clean);
        long asset = upload(owner, "item");
        var publicImage = http.getForEntity("/api/assets/" + asset + "/content", byte[].class);
        assertThat(publicImage.getStatusCode().value()).isEqualTo(200);
        assertThat(publicImage.getBody()).isEqualTo(clean);
        assertThat(jdbc.queryForObject("SELECT size_bytes FROM media_assets WHERE id=?", Long.class, asset))
                .isEqualTo((long) clean.length);
        provider.expect(requestTo(ENDPOINT))
                .andExpect(jsonPath("$.messages[0].content[1].image_url.url")
                        .value("data:image/png;base64," + Base64.getEncoder().encodeToString(clean)))
                .andRespond(withSuccess(result(), MediaType.APPLICATION_JSON));
        recognize(owner, Map.of("assetId", asset), 200);
        assertThat(usage(owner)).isEqualTo(1);
        long card = upload(owner, "certification");
        assertThat(http.getForEntity("/api/assets/" + card + "/content", JsonNode.class)
                .getStatusCode().value()).isEqualTo(401);
        assertThat(http.exchange("/api/assets/" + card + "/content", HttpMethod.GET,
                new HttpEntity<>(headers(owner)), byte[].class).getBody()).isEqualTo(clean);
    }

    @Test
    void legacyMetadataNeverReachesPublicDownloadPrivateDownloadOrProviderAndOriginalsStayUnchanged() throws Exception {
        User owner = user("authorized");
        User stranger = user("authorized");
        byte[] clean = image.clone();
        byte[] historical = pngWithPrivateMetadata(clean);
        long item = upload(owner, "item");
        long card = upload(owner, "certification");
        for (long asset : new long[]{item, card}) {
            Path stored = storedAsset(asset);
            // Only this test container and generated test-media directory are altered.
            java.nio.file.Files.write(stored, historical);
            jdbc.update("UPDATE media_assets SET size_bytes=? WHERE id=?", historical.length, asset);
        }
        assertThat(http.getForEntity("/api/assets/" + item + "/content", byte[].class).getBody()).isEqualTo(clean);
        assertThat(http.getForEntity("/api/assets/" + card + "/content", JsonNode.class)
                .getStatusCode().value()).isEqualTo(401);
        assertThat(http.exchange("/api/assets/" + card + "/content", HttpMethod.GET,
                new HttpEntity<>(headers(stranger)), JsonNode.class).getStatusCode().value()).isEqualTo(403);
        var privateDownload = http.exchange("/api/assets/" + card + "/content", HttpMethod.GET,
                new HttpEntity<>(headers(owner)), byte[].class);
        assertThat(privateDownload.getStatusCode().value()).isEqualTo(200);
        assertThat(privateDownload.getHeaders().getCacheControl()).contains("no-store");
        assertThat(privateDownload.getBody()).isEqualTo(clean);
        provider.expect(requestTo(ENDPOINT))
                .andExpect(jsonPath("$.messages[0].content[1].image_url.url")
                        .value("data:image/png;base64," + Base64.getEncoder().encodeToString(clean)))
                .andRespond(withSuccess(result(), MediaType.APPLICATION_JSON));
        recognize(owner, Map.of("assetId", item), 200);
        assertThat(usage(owner)).isEqualTo(1);
        for (long asset : new long[]{item, card}) {
            assertThat(java.nio.file.Files.readAllBytes(storedAsset(asset))).isEqualTo(historical);
            assertThat(jdbc.queryForObject("SELECT size_bytes FROM media_assets WHERE id=?", Long.class, asset))
                    .isEqualTo((long) historical.length);
        }
    }

    @Test
    void unreadableLegacyAssetReturnsSafeErrorsWithoutProviderCallOrQuotaConsumption() throws Exception {
        User owner = user("authorized");
        long asset = upload(owner, "item");
        java.nio.file.Files.writeString(storedAsset(asset), "private-GPS-corrupt-photo");
        var download = http.getForEntity("/api/assets/" + asset + "/content", JsonNode.class);
        assertThat(download.getStatusCode().value()).isEqualTo(404);
        assertThat(download.getBody().path("message").asString()).contains("重新上传");
        assertThat(download.getBody().toString()).doesNotContain("private-GPS", MEDIA_ROOT);
        JsonNode failure = recognize(owner, Map.of("assetId", asset), 404);
        assertThat(failure.path("message").asString()).contains("重新上传");
        assertThat(failure.toString()).doesNotContain("private-GPS", MEDIA_ROOT);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM ai_usage WHERE user_id=?", Integer.class, owner.getId())).isZero();
    }

    private Path storedAsset(long asset) {
        String key = jdbc.queryForObject("SELECT storage_key FROM media_assets WHERE id=?", String.class, asset);
        return Path.of(MEDIA_ROOT).resolve(key);
    }

    private byte[] pngWithPrivateMetadata(byte[] clean) throws Exception {
        byte[] text = "Comment\0private-GPS-device-timestamp".getBytes(java.nio.charset.StandardCharsets.US_ASCII);
        byte[] name = "tEXt".getBytes(java.nio.charset.StandardCharsets.US_ASCII);
        var crc = new java.util.zip.CRC32();
        crc.update(name);
        crc.update(text);
        var bytes = new ByteArrayOutputStream();
        bytes.write(clean, 0, clean.length - 12);
        bytes.write(java.nio.ByteBuffer.allocate(4).putInt(text.length).array());
        bytes.write(name);
        bytes.write(text);
        bytes.write(java.nio.ByteBuffer.allocate(4).putInt((int) crc.getValue()).array());
        bytes.write(clean, clean.length - 12, 12);
        bytes.write(text); // Trailing payload also must not reach storage or the provider.
        return bytes.toByteArray();
    }

    private String result() throws Exception {
        JsonMapper mapper = new JsonMapper();
        String content = mapper.writeValueAsString(Map.of("title", "蓝色水杯",
                "description", "蓝色水杯，号码13800000000", "category", "生活用品"));
        return mapper.writeValueAsString(Map.of("choices", List.of(Map.of("message", Map.of("content", content)))));
    }

    private User user(String status) {
        User user = new User();
        user.setOpenid("ai-http-test-" + UUID.randomUUID());
        user.setNickname("识图测试同学");
        user.setStatus(status);
        user.setRole("user");
        users.insert(user);
        return user;
    }

    private HttpHeaders headers(User user) {
        HttpHeaders headers = new HttpHeaders();
        if (user != null) headers.setBearerAuth(jwt.generateToken(user.getId()));
        return headers;
    }

    private ResponseEntity<JsonNode> request(User user, Map<String, Object> body) {
        HttpHeaders headers = headers(user);
        headers.setContentType(MediaType.APPLICATION_JSON);
        return http.postForEntity("/api/ai/recognize", new HttpEntity<>(body, headers), JsonNode.class);
    }

    private JsonNode recognize(User user, Map<String, Object> body, int status) {
        var response = request(user, body);
        assertThat(response.getStatusCode().value()).isEqualTo(status);
        assertThat(response.getBody()).isNotNull();
        return response.getBody();
    }

    private int usage(User user) {
        return jdbc.queryForObject("SELECT request_count FROM ai_usage WHERE user_id=?", Integer.class, user.getId());
    }

    private long upload(User owner, String purpose) {
        var parts = new LinkedMultiValueMap<String, Object>();
        HttpHeaders fileHeaders = new HttpHeaders();
        fileHeaders.setContentType(MediaType.IMAGE_PNG);
        parts.add("file", new HttpEntity<>(new ByteArrayResource(image) {
            @Override public String getFilename() { return "generated-test.png"; }
        }, fileHeaders));
        parts.add("purpose", purpose);
        HttpHeaders headers = headers(owner);
        headers.setContentType(MediaType.MULTIPART_FORM_DATA);
        var response = http.postForEntity("/api/assets", new HttpEntity<>(parts, headers), JsonNode.class);
        assertThat(response.getStatusCode().value()).isEqualTo(200);
        assertThat(response.getBody()).isNotNull();
        long asset = response.getBody().path("assetId").asLong();
        assertThat(asset).isPositive();
        return asset;
    }
}

package com.example.lostfound;

import com.example.lostfound.entity.User;
import com.example.lostfound.mapper.UserMapper;
import com.example.lostfound.util.JwtUtil;
import tools.jackson.databind.JsonNode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.resttestclient.TestRestTemplate;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureTestRestTemplate;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.util.LinkedMultiValueMap;
import org.testcontainers.mysql.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.nio.file.Path;
import java.nio.file.Files;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.http.HttpMethod.*;

/** Real HTTP, multipart, JWT and MySQL, with no real accounts or external AI calls. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"ai.enabled=false", "spring.flyway.baseline-on-migrate=false", "server.address=127.0.0.1"})
@ActiveProfiles("prod")
@AutoConfigureTestRestTemplate
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@Testcontainers(disabledWithoutDocker = true)
@Timeout(120)
class HttpWorkflowIntegrationTest {
    @Container
    static final MySQLContainer MYSQL = new MySQLContainer("mysql:8.0");
    private static final String SECRET = UUID.randomUUID() + UUID.randomUUID().toString();
    private static final String MEDIA_ROOT = Path.of(System.getProperty("java.io.tmpdir"),
            "lostfound-http-workflow-" + UUID.randomUUID()).toAbsolutePath().toString();
    private static final byte[] PNG = com.example.lostfound.util.TestImages.png();

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry properties) {
        properties.add("spring.datasource.url", MYSQL::getJdbcUrl);
        properties.add("spring.datasource.username", MYSQL::getUsername);
        properties.add("spring.datasource.password", MYSQL::getPassword);
        properties.add("jwt.secret", () -> SECRET);
        properties.add("wechat.appid", () -> "test-only-app-id");
        properties.add("wechat.secret", () -> "test-only-app-secret");
        properties.add("app.public-api-base-url", () -> "https://api.school.edu/api");
        properties.add("media.upload-dir", () -> MEDIA_ROOT);
    }

    @Autowired TestRestTemplate http;
    @Autowired UserMapper users;
    @Autowired JwtUtil jwt;
    @Autowired JdbcTemplate jdbc;

    @BeforeEach
    void boundHttpTimeouts() {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(2000);
        factory.setReadTimeout(5000);
        http.getRestTemplate().setRequestFactory(factory);
    }

    @Test
    void frameworkUpgradePreservesJsonDatesAndRealSqlPagination() {
        User owner = user("authorized", "user");
        String marker = "HTTP分页-" + UUID.randomUUID();
        long first = json(owner, POST, "/items", itemBody("lost", marker + "甲", List.of()), 200)
                .path("item").path("id").asLong();
        long second = json(owner, POST, "/items", itemBody("lost", marker + "乙", List.of()), 200)
                .path("item").path("id").asLong();
        // MySQL stores second precision here; equal timestamps must not destabilize pages.
        jdbc.update("UPDATE items SET created_at='2026-01-01 12:00:00' WHERE id IN (?, ?)", first, second);
        JsonNode detail = json(null, GET, "/items/" + first, null, 200);
        for (String field : List.of("createdAt", "updatedAt", "expireAt")) {
            assertThat(detail.path(field).isString()).as(field + " remains an ISO date string").isTrue();
            assertThat(java.time.LocalDateTime.parse(detail.path(field).asString())).isNotNull();
        }
        JsonNode pageOne = json(null, GET, "/items?keyword=" + marker + "&page=1&pageSize=1", null, 200);
        JsonNode pageTwo = json(null, GET, "/items?keyword=" + marker + "&page=2&pageSize=1", null, 200);
        JsonNode pageThree = json(null, GET, "/items?keyword=" + marker + "&page=3&pageSize=1", null, 200);
        assertThat(pageOne.path("total").asLong()).isEqualTo(2);
        assertThat(pageTwo.path("total").asLong()).isEqualTo(2);
        assertThat(pageOne.path("items").size()).isEqualTo(1);
        assertThat(pageTwo.path("items").size()).isEqualTo(1);
        assertThat(pageOne.path("items").get(0).path("id").asLong()).isEqualTo(second);
        assertThat(pageTwo.path("items").get(0).path("id").asLong()).isEqualTo(first);
        assertThat(List.of(pageOne.path("items").get(0).path("id").asLong(),
                pageTwo.path("items").get(0).path("id").asLong())).containsExactlyInAnyOrder(first, second);
        assertThat(pageThree.path("items").size()).isZero();
    }

    @Test
    void campusCertificationRejectsOversizedFieldsAndSupportsReviewResubmission() {
        User applicant = user("unauthorized", "user");
        User duplicate = user("unauthorized", "user");
        User admin = user("authorized", "admin");
        long card = upload(applicant, "certification");
        long duplicateCard = upload(duplicate, "certification");
        String studentSuffix = "HTTP-STUDENT-" + applicant.getId();
        String studentId = "S".repeat(50 - studentSuffix.length()) + studentSuffix;
        String realName = "测".repeat(100);
        json(applicant, POST, "/auth/certification", Map.of("realName", "测试同学",
                "studentId", "X".repeat(51), "cardPhotoAssetId", card), 400);
        json(applicant, POST, "/auth/certification", Map.of("realName", "测".repeat(101),
                "studentId", studentId, "cardPhotoAssetId", card), 400);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM certifications WHERE user_id=?",
                Integer.class, applicant.getId())).isZero();
        Map<String, Object> body = Map.of("realName", " " + realName + " ",
                "studentId", " " + studentId + " ", "cardPhotoAssetId", card);
        json(applicant, POST, "/auth/certification", body, 200);
        JsonNode pendingUser = json(applicant, GET, "/auth/user", null, 200);
        assertThat(pendingUser.path("status").asString()).isEqualTo("unauthorized");
        assertThat(pendingUser.path("certificationStatus").asString()).isEqualTo("pending");
        assertThat(pendingUser.path("realName").asString()).isEqualTo(realName);
        assertThat(pendingUser.path("studentId").asString()).isEqualTo(studentId);
        json(applicant, POST, "/auth/certification", body, 400);
        json(duplicate, POST, "/auth/certification", Map.of("realName", "另一位测试同学",
                "studentId", studentId, "cardPhotoAssetId", duplicateCard), 409);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM certifications WHERE user_id=?",
                Integer.class, duplicate.getId())).isZero();
        json(duplicate, GET, "/auth/certifications/pending", null, 403);
        JsonNode pending = json(admin, GET, "/auth/certifications/pending", null, 200).path("certifications");
        assertThat(pending.size()).isEqualTo(1);
        long id = pending.get(0).path("id").asLong();
        json(duplicate, POST, "/auth/certification/" + id + "/review", Map.of("action", "accept"), 403);
        json(admin, POST, "/auth/certification/" + id + "/review",
                Map.of("action", "reject", "reviewMsg", "测试照片需要重新确认"), 200);
        JsonNode rejected = json(applicant, GET, "/auth/user", null, 200);
        assertThat(rejected.path("certificationStatus").asString()).isEqualTo("rejected");
        assertThat(rejected.path("realName").isNull()).isTrue();
        assertThat(rejected.path("studentId").isNull()).isTrue();
        json(applicant, POST, "/auth/certification", body, 200);
        assertThat(jdbc.queryForObject("SELECT reviewer_id FROM certifications WHERE id=?", Long.class, id)).isNull();
        json(admin, POST, "/auth/certification/" + id + "/review", Map.of("action", "accept"), 200);
        json(admin, POST, "/auth/certification/" + id + "/review", Map.of("action", "accept"), 409);
        assertThat(json(applicant, GET, "/auth/user", null, 200).path("status").asString()).isEqualTo("authorized");
        long itemPhoto = upload(applicant, "item");
        json(applicant, POST, "/items", itemBody("lost", "HTTP认证后物品", List.of(itemPhoto)), 200);
        json(applicant, POST, "/auth/certification", body, 409);
    }

    @Test
    void invalidIdentifiersAndMalformedHttpBodiesNeverChangeRecords() {
        User owner = user("authorized", "user");
        User applicant = user("authorized", "user");
        long asset = upload(owner, "item");
        long itemId = json(owner, POST, "/items", itemBody("lost", "HTTP参数边界物品", List.of(asset)), 200)
                .path("item").path("id").asLong();
        var overflowBase = java.math.BigInteger.ONE.shiftLeft(64);
        for (Object invalid : List.of(itemId + 0.5, overflowBase.add(java.math.BigInteger.valueOf(itemId)))) {
            json(applicant, POST, "/applications", Map.of("itemId", invalid, "content", "无效 ID 不应提交"), 400);
        }
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM applications WHERE item_id=?",
                Integer.class, itemId)).isZero();
        for (Object invalid : List.of(asset + 0.5, overflowBase.add(java.math.BigInteger.valueOf(asset)))) {
            json(owner, PUT, "/items/" + itemId, Map.of("imageAssetIds", List.of(invalid)), 400);
        }
        assertThat(json(null, GET, "/items/" + itemId, null, 200).path("images").asString()).isEqualTo("[" + asset + "]");
        for (String payload : List.of("{", "null", "[]")) {
            json(owner, POST, "/items", payload, 400);
            json(applicant, POST, "/applications", payload, 400);
            json(applicant, POST, "/auth/certification", payload, 400);
        }
        json(null, GET, "/items/search", null, 400);
        json(owner, GET, "/items/not-an-id", null, 400);
        json(applicant, GET, "/applications", null, 405);
        HttpHeaders plainText = headers(applicant);
        plainText.setContentType(MediaType.TEXT_PLAIN);
        assertThat(http.postForEntity("/api/applications", new HttpEntity<>("{}", plainText), JsonNode.class)
                .getStatusCode().value()).isEqualTo(415);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM items WHERE publisher_id=?",
                Integer.class, owner.getId())).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM certifications WHERE user_id=?",
                Integer.class, applicant.getId())).isZero();
        long application = json(applicant, POST, "/applications", Map.of("itemId", itemId, "content", "有效线索"), 200)
                .path("application").path("id").asLong();
        long chat = json(owner, POST, "/applications/" + application + "/handle", Map.of("action", "accept"), 200)
                .path("conversationId").asLong();
        long message = json(applicant, POST, "/conversations/" + chat + "/messages", Map.of("content", "未读消息"), 200)
                .path("message").path("id").asLong();
        for (Object invalid : List.of(message + 0.5, overflowBase.add(java.math.BigInteger.valueOf(message)))) {
            json(owner, POST, "/conversations/" + chat + "/read", Map.of("messageId", invalid), 400);
        }
        assertThat(json(owner, GET, "/messages/count", null, 200).path("conversationCount").asLong()).isEqualTo(1);
    }

    @Test
    void sendingDoesNotMarkUnseenIncomingMessagesAsRead() {
        User owner = user("authorized", "user");
        User applicant = user("authorized", "user");
        long itemId = json(owner, POST, "/items", itemBody("found", "未读回执边界", List.of()), 200)
                .path("item").path("id").asLong();
        long application = json(applicant, POST, "/applications",
                Map.of("itemId", itemId, "content", "申请沟通"), 200)
                .path("application").path("id").asLong();
        long chat = json(owner, POST, "/applications/" + application + "/handle",
                Map.of("action", "accept"), 200).path("conversationId").asLong();
        String messagesPath = "/conversations/" + chat + "/messages";

        long incoming = json(owner, POST, messagesPath, Map.of("content", "尚未被申请人显示的消息"), 200)
                .path("message").path("id").asLong();
        assertConversationUnread(applicant, chat, 1);
        long reply = json(applicant, POST, messagesPath, Map.of("content", "在加载新消息前发送"), 200)
                .path("message").path("id").asLong();
        // Receiving an acknowledgement for our own outgoing message is not a read receipt.
        assertConversationUnread(applicant, chat, 1);
        assertConversationUnread(owner, chat, 1);
        json(applicant, GET, messagesPath, null, 200);
        assertConversationUnread(applicant, chat, 1);
        json(applicant, POST, "/conversations/" + chat + "/read", Map.of("messageId", incoming), 200);
        assertConversationUnread(applicant, chat, 0);

        long next = json(owner, POST, messagesPath, Map.of("content", "发布者也未显示对方的回复"), 200)
                .path("message").path("id").asLong();
        assertThat(next).isGreaterThan(reply);
        assertConversationUnread(owner, chat, 1);
        assertConversationUnread(applicant, chat, 1);
        json(owner, POST, "/conversations/" + chat + "/read", Map.of("messageId", reply), 200);
        assertConversationUnread(owner, chat, 0);
        // A delayed older receipt must not clear the new incoming message.
        json(applicant, POST, "/conversations/" + chat + "/read", Map.of("messageId", incoming), 200);
        assertConversationUnread(applicant, chat, 1);
        json(applicant, POST, "/conversations/" + chat + "/read", Map.of("messageId", next), 200);
        assertConversationUnread(applicant, chat, 0);
    }

    @Test
    void readReceiptUsesLastIncomingMessageAndIgnoresOwnOrOldIds() {
        User owner = user("authorized", "user");
        User applicant = user("authorized", "user");
        long itemId = json(owner, POST, "/items", itemBody("found", "已读边界测试物品", List.of()), 200)
                .path("item").path("id").asLong();
        long application = json(applicant, POST, "/applications",
                Map.of("itemId", itemId, "content", "申请沟通"), 200)
                .path("application").path("id").asLong();
        long chat = json(owner, POST, "/applications/" + application + "/handle",
                Map.of("action", "accept"), 200).path("conversationId").asLong();
        String messagesPath = "/conversations/" + chat + "/messages";

        long incoming = json(owner, POST, messagesPath, Map.of("content", "第一条对方消息"), 200)
                .path("message").path("id").asLong();
        long own = json(applicant, POST, messagesPath, Map.of("content", "自己的最新消息"), 200)
                .path("message").path("id").asLong();
        long laterIncoming = json(owner, POST, messagesPath, Map.of("content", "尚未显示的对方消息"), 200)
                .path("message").path("id").asLong();

        json(applicant, POST, "/conversations/" + chat + "/read", Map.of("messageId", own), 200);
        assertThat(jdbc.queryForObject("SELECT applicant_read_id FROM conversations WHERE id = ?",
                Long.class, chat)).isEqualTo(incoming);
        assertConversationUnread(applicant, chat, 1);

        json(applicant, POST, "/conversations/" + chat + "/read", Map.of("messageId", incoming), 200);
        assertThat(jdbc.queryForObject("SELECT applicant_read_id FROM conversations WHERE id = ?",
                Long.class, chat)).isEqualTo(incoming);
        assertConversationUnread(applicant, chat, 1);

        json(applicant, POST, "/conversations/" + chat + "/read", Map.of("messageId", laterIncoming), 200);
        assertThat(jdbc.queryForObject("SELECT applicant_read_id FROM conversations WHERE id = ?",
                Long.class, chat)).isEqualTo(laterIncoming);
        assertConversationUnread(applicant, chat, 0);
    }

    @Test
    void readReceiptWithoutAnEarlierIncomingMessageIsSuccessfulNoOp() {
        User owner = user("authorized", "user");
        User applicant = user("authorized", "user");
        long itemId = json(owner, POST, "/items", itemBody("lost", "无对方消息测试物品", List.of()), 200)
                .path("item").path("id").asLong();
        long application = json(applicant, POST, "/applications",
                Map.of("itemId", itemId, "content", "提供线索"), 200)
                .path("application").path("id").asLong();
        long chat = json(owner, POST, "/applications/" + application + "/handle",
                Map.of("action", "accept"), 200).path("conversationId").asLong();
        long own = json(applicant, POST, "/conversations/" + chat + "/messages",
                Map.of("content", "我先发送，没有对方消息"), 200).path("message").path("id").asLong();

        json(applicant, POST, "/conversations/" + chat + "/read", Map.of("messageId", own), 200);

        assertThat(jdbc.queryForObject("SELECT applicant_read_id FROM conversations WHERE id = ?",
                Long.class, chat)).isZero();
        assertConversationUnread(applicant, chat, 0);
    }

    @Test
    void readAllHonorsMaxIdAndRejectsInvalidCutoffs() {
        User user = user("authorized", "user");
        long first = notification(user, "第一条通知");
        long second = notification(user, "第二条通知");

        json(user, POST, "/messages/read-all", Map.of("maxId", first), 200);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM messages WHERE id = ? AND is_read = TRUE",
                Integer.class, first)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM messages WHERE id = ? AND is_read = TRUE",
                Integer.class, second)).isZero();
        assertThat(json(user, GET, "/messages/count", null, 200)
                .path("notificationCount").asLong()).isEqualTo(1);

        long third = notification(user, "请求截止后新增通知");
        assertThat(json(user, GET, "/messages/count", null, 200)
                .path("notificationCount").asLong()).isEqualTo(2);
        json(user, POST, "/messages/read-all", Map.of("maxId", third), 200);
        assertThat(json(user, GET, "/messages/count", null, 200)
                .path("notificationCount").asLong()).isZero();

        for (Object invalid : List.of(Map.of(), Map.of("maxId", 0), Map.of("maxId", -1),
                Map.of("maxId", 1.5), Map.of("maxId", "abc"),
                Map.of("maxId", java.math.BigInteger.ONE.shiftLeft(64)))) {
            json(user, POST, "/messages/read-all", invalid, 400);
        }
        json(user, POST, "/messages/read-all", null, 400);
    }

    @Test
    void publicCommentPathIsExactAndUnknownApiReturnsJson404() {
        json(null, GET, "/comments/item/1/extra", null, 401);
        json(null, GET, "/comments/item/not-a-number", null, 401);

        User user = user("authorized", "user");
        json(user, GET, "/comments/item/1/extra", null, 404);
        JsonNode missing = json(user, GET, "/does-not-exist", null, 404);
        assertThat(missing.path("success").asBoolean()).isFalse();
        assertThat(missing.path("message").asString()).isNotBlank();
    }

    private long notification(User receiver, String title) {
        jdbc.update("INSERT INTO messages (receiver_id, type, title, content, is_read, created_at) "
                        + "VALUES (?, 'system_notice', ?, ?, FALSE, NOW())",
                receiver.getId(), title, title);
        return jdbc.queryForObject("SELECT MAX(id) FROM messages WHERE receiver_id = ?",
                Long.class, receiver.getId());
    }

    private void assertConversationUnread(User participant, long chat, long expected) {
        JsonNode conversations = json(participant, GET, "/conversations", null, 200).path("conversations");
        assertThat(conversations.size()).isEqualTo(1);
        assertThat(conversations.get(0).path("id").asLong()).isEqualTo(chat);
        assertThat(conversations.get(0).path("unreadCount").asLong()).isEqualTo(expected);
        JsonNode total = json(participant, GET, "/messages/count", null, 200);
        assertThat(total.path("conversationCount").asLong()).isEqualTo(expected);
        assertThat(total.path("count").asLong()).isEqualTo(
                total.path("notificationCount").asLong() + expected);
    }

    @Test
    void publishEditApproveChatAndResolveOverRealHttp() {
        User owner = user("authorized", "user");
        User applicant = user("authorized", "user");
        User other = user("authorized", "user");
        User admin = user("authorized", "admin");
        User unverified = user("unauthorized", "user");

        json(null, GET, "/items/my", null, 401);
        HttpHeaders invalid = new HttpHeaders();
        invalid.setBearerAuth("not-a-jwt");
        assertThat(http.exchange("/api/items/my", GET, new HttpEntity<>(invalid), JsonNode.class)
                .getStatusCode().value()).isEqualTo(401);
        json(null, POST, "/auth/login", Map.of("code", "mock_openid_demo"), 400);
        json(unverified, POST, "/items", itemBody("found", "未认证物品", List.of()), 403);
        long firstAsset = upload(owner, "item");
        long secondAsset = upload(owner, "item");
        long cardAsset = upload(owner, "certification");
        long otherAsset = upload(other, "item");
        var publicImage = image(null, firstAsset, 200);
        assertThat(publicImage.getHeaders().getContentType()).isEqualTo(MediaType.IMAGE_PNG);
        assertThat(publicImage.getBody()).isEqualTo(PNG);
        image(null, cardAsset, 401);
        image(other, cardAsset, 403);
        assertThat(image(owner, cardAsset, 200).getHeaders().getCacheControl()).contains("no-store");
        assertThat(image(admin, cardAsset, 200).getBody()).isEqualTo(PNG);
        json(other, POST, "/ai/recognize", Map.of("assetId", firstAsset), 400);
        json(owner, POST, "/ai/recognize", Map.of("assetId", cardAsset), 400);
        json(owner, POST, "/ai/recognize", Map.of("assetId", firstAsset), 503);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM ai_usage", Integer.class)).isZero();

        JsonNode created = json(owner, POST, "/items",
                itemBody("found", "HTTP蓝色水杯", List.of(firstAsset)), 200);
        long itemId = created.path("item").path("id").asLong();
        assertThat(itemId).isPositive();
        json(other, PUT, "/items/" + itemId, Map.of("title", "冒名修改"), 403);
        json(owner, PUT, "/items/" + itemId, Map.of("imageAssetIds", List.of(otherAsset)), 400);
        json(owner, PUT, "/items/" + itemId, Map.of("imageAssetIds", List.of(cardAsset)), 400);
        json(owner, PUT, "/items/" + itemId,
                Map.of("imageAssetIds", List.of(firstAsset, secondAsset), "tags", List.of("蓝色", "水杯")), 200);
        jdbc.update("UPDATE items SET phone = ?, location_lat = ?, location_lng = ? WHERE id = ?",
                "13800000000", 31.2, 121.5, itemId);
        JsonNode detail = json(null, GET, "/items/" + itemId, null, 200);
        assertThat(detail.path("images").asString()).isEqualTo("[" + firstAsset + "," + secondAsset + "]");
        assertThat(detail.path("tags").asString()).isEqualTo("[\"蓝色\",\"水杯\"]");
        assertThat(detail.has("phone") || detail.has("locationLat") || detail.has("locationLng")).isFalse();
        assertThat(detail.toString()).doesNotContain("13800000000");
        assertThat(json(null, GET, "/items?keyword=HTTP蓝色水杯&type=found&category=生活用品", null, 200)
                .path("total").asLong()).isEqualTo(1);
        json(owner, POST, "/applications", Map.of("itemId", itemId, "content", "本人不能申请"), 400);
        JsonNode applied = json(applicant, POST, "/applications",
                Map.of("itemId", itemId, "content", "杯盖底部有一处划痕"), 200).path("application");
        long applicationId = applied.path("id").asLong();
        assertThat(applied.path("type").asString()).isEqualTo("claim");
        json(applicant, POST, "/applications", Map.of("itemId", itemId, "content", "重复申请"), 400);
        json(other, POST, "/applications", Map.of("itemId", itemId, "content", "另一项证明"), 200);
        json(applicant, GET, "/applications/item/" + itemId, null, 403);
        assertThat(json(owner, GET, "/applications/item/" + itemId, null, 200).size()).isEqualTo(2);
        json(other, POST, "/applications/" + applicationId + "/handle", Map.of("action", "accept"), 403);
        long conversationId = json(owner, POST, "/applications/" + applicationId + "/handle",
                Map.of("action", "accept"), 200).path("conversationId").asLong();
        assertThat(conversationId).isPositive();
        assertThat(json(null, GET, "/items/" + itemId, null, 200).path("status").asString()).isEqualTo("processing");
        assertThat(json(null, GET, "/items?keyword=HTTP蓝色水杯", null, 200).path("total").asLong()).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM applications WHERE item_id=? AND status='closed'",
                Integer.class, itemId)).isEqualTo(1);
        json(owner, PUT, "/items/" + itemId, Map.of("title", "处理中不能修改"), 409);
        json(other, POST, "/applications", Map.of("itemId", itemId, "content", "处理中不能申请"), 409);
        json(other, GET, "/conversations/" + conversationId + "/messages", null, 403);
        json(other, POST, "/conversations/" + conversationId + "/messages", Map.of("content", "越权发信"), 403);
        long messageId = json(applicant, POST, "/conversations/" + conversationId + "/messages",
                Map.of("content", "可以在北校区大厅核实物品"), 200).path("message").path("id").asLong();
        assertThat(json(owner, GET, "/messages/count", null, 200).path("conversationCount").asLong()).isEqualTo(1);
        assertThat(json(owner, GET, "/conversations/" + conversationId + "/messages", null, 200)
                .path("messages").get(0).path("id").asLong()).isEqualTo(messageId);
        json(other, POST, "/conversations/" + conversationId + "/read", Map.of("messageId", messageId), 403);
        json(owner, POST, "/conversations/" + conversationId + "/read", Map.of("messageId", messageId), 200);
        assertThat(json(owner, GET, "/messages/count", null, 200).path("conversationCount").asLong()).isZero();
        json(owner, POST, "/conversations/" + conversationId + "/messages", Map.of("content", "好的"), 200);
        json(other, POST, "/items/" + itemId + "/resolve", null, 403);
        json(owner, POST, "/items/" + itemId + "/resolve", null, 200);
        assertThat(json(null, GET, "/items/" + itemId, null, 200).path("status").asString()).isEqualTo("resolved");
        json(owner, POST, "/items/" + itemId + "/renew", null, 409);
        json(applicant, POST, "/conversations/" + conversationId + "/messages", Map.of("content", "结案后不能发信"), 409);
        assertThat(json(applicant, GET, "/conversations/" + conversationId + "/messages", null, 200)
                .path("messages").size()).isEqualTo(2);
    }

    @Test
    void reopenKeepsOldHistoryReadOnlyAndAllowsANewHelpConversation() {
        User owner = user("authorized", "user");
        User first = user("authorized", "user");
        User second = user("authorized", "user");
        long itemId = json(owner, POST, "/items", itemBody("lost", "HTTP红色围巾", List.of()), 200)
                .path("item").path("id").asLong();
        JsonNode applied = json(first, POST, "/applications", Map.of("itemId", itemId, "content", "我见过围巾"), 200)
                .path("application");
        assertThat(applied.path("type").asString()).isEqualTo("help");
        long oldChat = json(owner, POST, "/applications/" + applied.path("id").asLong() + "/handle",
                Map.of("action", "accept"), 200).path("conversationId").asLong();
        json(first, POST, "/conversations/" + oldChat + "/messages", Map.of("content", "第一条线索"), 200);
        json(second, POST, "/items/" + itemId + "/reopen", null, 403);
        json(owner, POST, "/items/" + itemId + "/reopen", null, 200);
        assertThat(json(null, GET, "/items?keyword=HTTP红色围巾", null, 200).path("total").asLong()).isEqualTo(1);
        JsonNode history = json(first, GET, "/conversations/" + oldChat + "/messages", null, 200);
        assertThat(history.path("conversation").path("status").asString()).isEqualTo("closed");
        assertThat(history.path("messages").get(0).path("content").asString()).isEqualTo("第一条线索");
        json(first, POST, "/conversations/" + oldChat + "/messages", Map.of("content", "旧会话不能发信"), 409);
        long secondApplication = json(second, POST, "/applications", Map.of("itemId", itemId, "content", "另一条线索"), 200)
                .path("application").path("id").asLong();
        long newChat = json(owner, POST, "/applications/" + secondApplication + "/handle",
                Map.of("action", "accept"), 200).path("conversationId").asLong();
        assertThat(newChat).isPositive().isNotEqualTo(oldChat);
        json(first, GET, "/conversations/" + newChat + "/messages", null, 403);
        json(second, POST, "/conversations/" + newChat + "/messages", Map.of("content", "新会话可沟通"), 200);
        json(owner, POST, "/items/" + itemId + "/resolve", null, 200);
    }

    @Test
    void simultaneousHttpApprovalsCreateOnlyOneConversation() throws Exception {
        User owner = user("authorized", "user");
        User first = user("authorized", "user");
        User second = user("authorized", "user");
        long itemId = json(owner, POST, "/items", itemBody("found", "HTTP并发测试物品", List.of()), 200)
                .path("item").path("id").asLong();
        long one = json(first, POST, "/applications", Map.of("itemId", itemId, "content", "第一份证明"), 200)
                .path("application").path("id").asLong();
        long two = json(second, POST, "/applications", Map.of("itemId", itemId, "content", "第二份证明"), 200)
                .path("application").path("id").asLong();
        CountDownLatch start = new CountDownLatch(1);
        var executor = Executors.newFixedThreadPool(2);
        try {
            var a = executor.submit(() -> { start.await(); return request(owner, POST,
                    "/applications/" + one + "/handle", Map.of("action", "accept")).getStatusCode().value(); });
            var b = executor.submit(() -> { start.await(); return request(owner, POST,
                    "/applications/" + two + "/handle", Map.of("action", "accept")).getStatusCode().value(); });
            start.countDown();
            assertThat(List.of(a.get(20, TimeUnit.SECONDS), b.get(20, TimeUnit.SECONDS)))
                    .containsExactlyInAnyOrder(200, 409);
        } finally {
            executor.shutdownNow();
        }
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM conversations WHERE item_id=?", Integer.class, itemId))
                .isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM applications WHERE item_id=? AND status='accepted'",
                Integer.class, itemId)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT status FROM items WHERE id=?", String.class, itemId)).isEqualTo("processing");
    }

    @Test
    void realMiniProgramPageHandlersCompleteWorkflowAgainstIsolatedHttpAndMySql() throws Exception {
        Map<String, Object> roles = new java.util.LinkedHashMap<>();
        User owner = null;
        for (String name : List.of("owner", "applicant", "other", "next")) {
            User account = user("authorized", "user");
            roles.put(name, Map.of("id", account.getId(), "token", jwt.generateToken(account.getId())));
            if (name.equals("owner")) owner = account;
        }
        var fixture = Map.of("api", http.getRootUri().replace("localhost", "127.0.0.1") + "/api",
                "roles", roles, "assets", List.of(upload(owner, "item"), upload(owner, "item")));
        Path script = Path.of(System.getProperty("basedir", "."), "..", "tests", "integration",
                "mini-program-workflow.mjs").toAbsolutePath().normalize();
        assertThat(script).isRegularFile();
        Path log = Files.createTempFile("lostfound-page-http-", ".log");
        ProcessBuilder builder = new ProcessBuilder("node", script.toString())
                .redirectErrorStream(true).redirectOutput(log.toFile());
        // Node needs its executable PATH but must not inherit project secrets.
        var environment = builder.environment();
        environment.clear();
        for (String name : List.of("PATH", "Path", "SystemRoot", "WINDIR", "TEMP", "TMP")) {
            String value = System.getenv(name);
            if (value != null) environment.put(name, value);
        }
        environment.put("LOSTFOUND_WORKFLOW_FIXTURE", new tools.jackson.databind.json.JsonMapper().writeValueAsString(fixture));
        Process process = builder.start();
        try {
            assertThat(process.waitFor(60, TimeUnit.SECONDS)).as("Page workflow must finish; test log: %s", log).isTrue();
            assertThat(process.exitValue()).as("Page HTTP workflow: %s", Files.readString(log)).isZero();
            assertThat(Files.readString(log)).contains("MINI_PROGRAM_HTTP_WORKFLOW_OK");
        } finally {
            if (process.isAlive()) process.destroyForcibly().waitFor(5, TimeUnit.SECONDS);
        }
    }

    private User user(String status, String role) {
        User user = new User();
        user.setOpenid("http-test-" + UUID.randomUUID());
        user.setNickname("HTTP测试同学");
        user.setStatus(status);
        user.setRole(role);
        users.insert(user);
        return user;
    }

    private Map<String, Object> itemBody(String type, String title, List<Long> images) {
        return Map.of("type", type, "title", title, "description", "仅为自动验收创建的测试物品",
                "locationName", "北校区图书馆", "category", "生活用品", "imageAssetIds", images);
    }

    private HttpHeaders headers(User user) {
        HttpHeaders headers = new HttpHeaders();
        if (user != null) headers.setBearerAuth(jwt.generateToken(user.getId()));
        return headers;
    }

    private ResponseEntity<JsonNode> request(User user, HttpMethod method, String path, Object body) {
        HttpHeaders headers = headers(user);
        headers.setContentType(MediaType.APPLICATION_JSON);
        return http.exchange("/api" + path, method, new HttpEntity<>(body, headers), JsonNode.class);
    }

    private JsonNode json(User user, HttpMethod method, String path, Object body, int status) {
        var response = request(user, method, path, body);
        assertThat(response.getStatusCode().value()).as("%s %s", method, path).isEqualTo(status);
        assertThat(response.getBody()).as("JSON response for %s", path).isNotNull();
        return response.getBody();
    }

    private long upload(User owner, String purpose) {
        var parts = new LinkedMultiValueMap<String, Object>();
        HttpHeaders fileHeaders = new HttpHeaders();
        fileHeaders.setContentType(MediaType.IMAGE_PNG);
        parts.add("file", new HttpEntity<>(new ByteArrayResource(PNG) {
            @Override public String getFilename() { return "generated-test.png"; }
        }, fileHeaders));
        parts.add("purpose", purpose);
        HttpHeaders headers = headers(owner);
        headers.setContentType(MediaType.MULTIPART_FORM_DATA);
        var response = http.postForEntity("/api/assets", new HttpEntity<>(parts, headers), JsonNode.class);
        assertThat(response.getStatusCode().value()).isEqualTo(200);
        assertThat(response.getBody()).isNotNull();
        long id = response.getBody().path("assetId").asLong();
        assertThat(id).isPositive();
        return id;
    }

    private ResponseEntity<byte[]> image(User user, long id, int status) {
        var response = http.exchange("/api/assets/" + id + "/content", GET,
                new HttpEntity<>(headers(user)), byte[].class);
        assertThat(response.getStatusCode().value()).isEqualTo(status);
        return response;
    }
}

package com.example.lostfound;

import com.example.lostfound.entity.Item;
import com.example.lostfound.entity.User;
import com.example.lostfound.config.ScheduledTask;
import com.example.lostfound.mapper.ItemMapper;
import com.example.lostfound.mapper.UserMapper;
import com.example.lostfound.service.AiUsageService;
import com.example.lostfound.util.JwtUtil;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.mysql.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import java.time.LocalDateTime;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("prod")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@Testcontainers(disabledWithoutDocker = true)
class WorkflowIntegrationTest {
    @Container
    static final MySQLContainer MYSQL = new MySQLContainer("mysql:8.0");

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry properties) {
        properties.add("spring.datasource.url", MYSQL::getJdbcUrl);
        properties.add("spring.datasource.username", MYSQL::getUsername);
        properties.add("spring.datasource.password", MYSQL::getPassword);
        properties.add("jwt.secret", () -> "test-only-signing-secret-at-least-thirty-two-chars");
        properties.add("wechat.appid", () -> "test-appid");
        properties.add("wechat.secret", () -> "test-only-wechat-secret");
        properties.add("app.public-api-base-url", () -> "https://api.school.edu/api");
        properties.add("media.upload-dir", () -> Path.of("target/test-media").toAbsolutePath().toString());
    }

    @Autowired MockMvc mvc;
    @Autowired UserMapper users;
    @Autowired ItemMapper items;
    @Autowired JdbcTemplate jdbc;
    @Autowired JwtUtil jwt;
    @Autowired AiUsageService aiUsage;
    @Autowired ScheduledTask scheduledTask;

    @Test
    void expiryTaskAlsoHandlesLegacyActiveItemsWithoutAnExpiryDate() {
        User publisher = user("authorized");
        Item legacy = item(publisher, "lost");
        jdbc.update("UPDATE items SET expire_at = NULL WHERE id = ?", legacy.getId());

        scheduledTask.expireItems();

        assertThat(items.selectById(legacy.getId()).getStatus()).isEqualTo("expired");
    }

    @Test
    void myPostFiltersUseActualExpiryBeforeTheScheduledStatusUpdate() throws Exception {
        User publisher = user("authorized");
        Item activeExpired = item(publisher, "lost");
        Item activeFresh = item(publisher, "found");
        Item storedExpired = item(publisher, "lost");
        Item processingExpired = item(publisher, "found");
        var past = java.sql.Timestamp.valueOf(LocalDateTime.now().minusMinutes(2));
        jdbc.update("UPDATE items SET expire_at = ? WHERE id IN (?, ?, ?)", past,
                activeExpired.getId(), storedExpired.getId(), processingExpired.getId());
        jdbc.update("UPDATE items SET status = 'expired' WHERE id = ?", storedExpired.getId());
        jdbc.update("UPDATE items SET status = 'processing' WHERE id = ?", processingExpired.getId());

        var mapper = new tools.jackson.databind.json.JsonMapper();
        var expired = mapper.readTree(mvc.perform(get("/api/items/my?status=expired")
                .header("Authorization", bearer(publisher)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        List<Long> expiredIds = new ArrayList<>();
        expired.path("items").forEach(row -> expiredIds.add(row.path("id").asLong()));
        assertThat(expiredIds).containsExactlyInAnyOrder(activeExpired.getId(), storedExpired.getId());
        assertThat(expired.path("total").asLong()).isEqualTo(2);

        var active = mapper.readTree(mvc.perform(get("/api/items/my?status=active")
                .header("Authorization", bearer(publisher)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(active.path("total").asLong()).isEqualTo(1);
        assertThat(active.path("items").get(0).path("id").asLong()).isEqualTo(activeFresh.getId());
    }

    @Test
    void concurrentAiUsageNeverExceedsDailyLimit() throws Exception {
        User owner = user("authorized");
        CountDownLatch start = new CountDownLatch(1);
        var pool = Executors.newFixedThreadPool(10);
        try {
            var attempts = IntStream.range(0, 10).mapToObj(ignored -> pool.submit(() -> {
                start.await();
                return aiUsage.tryConsume(owner.getId());
            })).toList();
            start.countDown();
            int accepted = 0;
            for (var attempt : attempts) {
                if (attempt.get(30, TimeUnit.SECONDS)) accepted++;
            }
            assertThat(accepted).isEqualTo(5);
            assertThat(jdbc.queryForObject("SELECT request_count FROM ai_usage WHERE user_id = ?",
                    Integer.class, owner.getId())).isEqualTo(5);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void migrationAndApprovalChatClosure() throws Exception {
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM flyway_schema_history WHERE success = 1", Integer.class))
                .isGreaterThanOrEqualTo(4);
        User publisher = user("authorized");
        User first = user("authorized");
        User second = user("authorized");
        Item item = item(publisher, "found");
        jdbc.update("UPDATE items SET phone = ?, location_lat = ?, location_lng = ? WHERE id = ?",
                "13800000000", 31.2, 121.5, item.getId());

        mvc.perform(post("/api/applications").header("Authorization", bearer(first))
                .contentType("application/json")
                .content("{\"itemId\":" + item.getId() + ",\"content\":\"有物品特征\",\"type\":\"help\"}"))
                .andExpect(status().isBadRequest());
        String firstBody = mvc.perform(post("/api/applications").header("Authorization", bearer(first))
                .contentType("application/json")
                .content("{\"itemId\":" + item.getId() + ",\"content\":\"有物品特征\"}"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        long firstId = new tools.jackson.databind.json.JsonMapper()
                .readTree(firstBody).path("application").path("id").asLong();
        mvc.perform(post("/api/applications").header("Authorization", bearer(second))
                .contentType("application/json")
                .content("{\"itemId\":" + item.getId() + ",\"content\":\"另一项特征\"}"))
                .andExpect(status().isOk());
        mvc.perform(get("/api/applications/item/" + item.getId())
                .header("Authorization", bearer(first)))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/applications/item/" + item.getId())
                .header("Authorization", bearer(publisher)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].itemTitle").value(item.getTitle()))
                .andExpect(jsonPath("$[0].applicantName").value("Test"));
        mvc.perform(get("/api/applications/my/item/" + item.getId()))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/api/applications/my/item/" + item.getId())
                .header("Authorization", bearer(first)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.application.id").value(firstId))
                .andExpect(jsonPath("$.application.applicantId").value(first.getId()));
        mvc.perform(get("/api/applications/my").header("Authorization", bearer(first)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].itemTitle").value(item.getTitle()));
        mvc.perform(get("/api/applications/my/item/" + item.getId())
                .header("Authorization", bearer(publisher)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.application").value(org.hamcrest.Matchers.nullValue()));
        mvc.perform(post("/api/applications").header("Authorization", bearer(first))
                .contentType("application/json")
                .content("{\"itemId\":" + item.getId() + ",\"content\":\"重复\"}"))
                .andExpect(status().isBadRequest());

        String handled = mvc.perform(post("/api/applications/" + firstId + "/handle")
                .header("Authorization", bearer(publisher)).contentType("application/json")
                .content("{\"action\":\"accept\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.conversationId").isNumber())
                .andReturn().getResponse().getContentAsString();
        long conversationId = new tools.jackson.databind.json.JsonMapper().readTree(handled)
                .path("conversationId").asLong();
        assertThat(jdbc.queryForObject("SELECT status FROM items WHERE id = ?", String.class, item.getId()))
                .isEqualTo("processing");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM applications WHERE item_id = ? AND status = 'closed'",
                Integer.class, item.getId())).isEqualTo(1);
        mvc.perform(get("/api/items/" + item.getId())).andExpect(status().isOk())
                .andExpect(jsonPath("$.phone").doesNotExist())
                .andExpect(jsonPath("$.locationLat").doesNotExist())
                .andExpect(jsonPath("$.locationLng").doesNotExist());
        mvc.perform(post("/api/applications").header("Authorization", bearer(second))
                .contentType("application/json")
                .content("{\"itemId\":" + item.getId() + ",\"content\":\"再申请\"}"))
                .andExpect(status().isConflict());
        String firstMessage = mvc.perform(post("/api/conversations/" + conversationId + "/messages")
                .header("Authorization", bearer(first)).contentType("application/json")
                .content("{\"content\":\"我们在校门口见\"}"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        long firstMessageId = new tools.jackson.databind.json.JsonMapper().readTree(firstMessage)
                .path("message").path("id").asLong();
        String secondMessage = mvc.perform(post("/api/conversations/" + conversationId + "/messages")
                .header("Authorization", bearer(publisher)).contentType("application/json")
                .content("{\"content\":\"好的，我会带上物品\"}"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        long secondMessageId = new tools.jackson.databind.json.JsonMapper().readTree(secondMessage)
                .path("message").path("id").asLong();
        mvc.perform(post("/api/conversations/" + conversationId + "/messages")
                .header("Authorization", bearer(first)).contentType("application/json")
                .content("{\"content\":\"稍后见\"}"))
                .andExpect(status().isOk());
        mvc.perform(get("/api/conversations/" + conversationId + "/messages")
                .param("limit", "2").header("Authorization", bearer(first)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.hasMore").value(true))
                .andExpect(jsonPath("$.messages.length()").value(2))
                .andExpect(jsonPath("$.messages[0].id").value(secondMessageId));
        mvc.perform(get("/api/conversations/" + conversationId + "/messages")
                .param("limit", "2").param("beforeId", String.valueOf(secondMessageId))
                .header("Authorization", bearer(first)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.hasMore").value(false))
                .andExpect(jsonPath("$.messages.length()").value(1))
                .andExpect(jsonPath("$.messages[0].id").value(firstMessageId));
        mvc.perform(get("/api/conversations/" + conversationId + "/messages")
                .header("Authorization", bearer(second))).andExpect(status().isForbidden());
        // Replying is not proof that either incoming message was displayed.
        mvc.perform(get("/api/messages/count").header("Authorization", bearer(publisher)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.conversationCount").value(2));
        mvc.perform(post("/api/conversations/" + conversationId + "/read")
                .header("Authorization", bearer(publisher)).contentType("application/json")
                .content("{\"messageId\":" + firstMessageId + "}"))
                .andExpect(status().isOk());
        mvc.perform(get("/api/messages/count").header("Authorization", bearer(publisher)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.conversationCount").value(1));
        mvc.perform(post("/api/items/" + item.getId() + "/resolve")
                .header("Authorization", bearer(publisher))).andExpect(status().isOk());
        mvc.perform(post("/api/conversations/" + conversationId + "/messages")
                .header("Authorization", bearer(first)).contentType("application/json")
                .content("{\"content\":\"结案后消息\"}"))
                .andExpect(status().isConflict());
        mvc.perform(get("/api/conversations/" + conversationId + "/messages")
                .header("Authorization", bearer(first))).andExpect(status().isOk());
    }

    @Test
    void conversationListMovesAnOldConversationToTheTopAfterANewMessage() throws Exception {
        User publisher = user("authorized");
        User applicant = user("authorized");
        Item olderItem = item(publisher, "found");
        Item newerItem = item(publisher, "found");
        long olderConversationId = acceptApplication(submit(olderItem, applicant), publisher);
        long newerConversationId = acceptApplication(submit(newerItem, applicant), publisher);
        jdbc.update("UPDATE conversations SET created_at = ? WHERE id = ?",
                java.sql.Timestamp.valueOf(LocalDateTime.now().minusDays(2)), olderConversationId);
        jdbc.update("UPDATE conversations SET created_at = ? WHERE id = ?",
                java.sql.Timestamp.valueOf(LocalDateTime.now().minusDays(1)), newerConversationId);

        mvc.perform(get("/api/conversations").header("Authorization", bearer(applicant)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.conversations[0].id").value(newerConversationId));

        mvc.perform(post("/api/conversations/" + olderConversationId + "/messages")
                .header("Authorization", bearer(applicant)).contentType("application/json")
                .content("{\"content\":\"找到了新的物品线索\"}"))
                .andExpect(status().isOk());

        mvc.perform(get("/api/conversations").header("Authorization", bearer(applicant)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.conversations[0].id").value(olderConversationId))
                .andExpect(jsonPath("$.conversations[0].lastActivityAt").exists());
    }

    @Test
    void conversationListShowsUnreadMessagesOnlyToTheReceivingParticipant() throws Exception {
        User publisher = user("authorized");
        User applicant = user("authorized");
        User outsider = user("authorized");
        Item item = item(publisher, "found");
        long conversationId = acceptApplication(submit(item, applicant), publisher);

        String sent = mvc.perform(post("/api/conversations/" + conversationId + "/messages")
                        .header("Authorization", bearer(publisher)).contentType("application/json")
                        .content("{\"content\":\"我已找到物品\"}"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        long messageId = new tools.jackson.databind.json.JsonMapper().readTree(sent)
                .path("message").path("id").asLong();

        mvc.perform(get("/api/conversations").header("Authorization", bearer(applicant)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.conversations[0].unreadCount").value(1));
        mvc.perform(get("/api/conversations").header("Authorization", bearer(publisher)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.conversations[0].unreadCount").value(0));
        mvc.perform(get("/api/conversations").header("Authorization", bearer(outsider)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.conversations.length()").value(0));

        mvc.perform(post("/api/conversations/" + conversationId + "/read")
                        .header("Authorization", bearer(applicant)).contentType("application/json")
                        .content("{\"messageId\":" + messageId + "}"))
                .andExpect(status().isOk());
        mvc.perform(get("/api/conversations").header("Authorization", bearer(applicant)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.conversations[0].unreadCount").value(0));
    }

    @Test
    void productionStyleAuthAndLegacyFieldsAreRejected() throws Exception {
        mvc.perform(post("/api/auth/login").contentType("application/json")
                .content("{\"code\":\"mock_openid_demo\"}"))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/items/my")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/conversations")).andExpect(status().isUnauthorized());
        User publisher = user("authorized");
        mvc.perform(post("/api/items").header("Authorization", bearer(publisher))
                .contentType("application/json")
                .content("{\"type\":\"lost\",\"title\":\"测试物品\","
                        + "\"description\":\"有明显划痕\",\"locationName\":\"北校区\","
                        + "\"phone\":\"13800000000\"}"))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/api/items").header("Authorization", bearer(publisher))
                .contentType("application/json")
                .content("{\"type\":\"lost\",\"title\":\"测试物品\","
                        + "\"description\":\"有明显划痕\",\"locationName\":\"北校区\","
                        + "\"locationLat\":31.2,\"locationLng\":121.5}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void expiredItemRejectsCommentsBeforeScheduledStatusUpdate() throws Exception {
        User publisher = user("authorized");
        User commenter = user("authorized");
        Item item = item(publisher, "lost");
        jdbc.update("UPDATE items SET expire_at = ? WHERE id = ?",
                java.sql.Timestamp.valueOf(LocalDateTime.now().minusMinutes(1)), item.getId());

        mvc.perform(post("/api/comments").header("Authorization", bearer(commenter))
                .contentType("application/json")
                .content("{\"itemId\":" + item.getId() + ",\"content\":\"我看见蓝色水杯\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void expiredPostsRequireRenewalBeforeEditingOrHandlingOldApplicationsButCanBeResolved() throws Exception {
        User publisher = user("authorized");
        User applicant = user("authorized");
        Item item = item(publisher, "lost");
        long applicationId = submit(item, applicant);
        jdbc.update("UPDATE items SET expire_at = ? WHERE id = ?",
                java.sql.Timestamp.valueOf(LocalDateTime.now().minusMinutes(2)), item.getId());

        mvc.perform(post("/api/applications/" + applicationId + "/handle")
                .header("Authorization", bearer(publisher)).contentType("application/json")
                .content("{\"action\":\"accept\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("物品已过期，请先延期后处理申请"));
        mvc.perform(put("/api/items/" + item.getId()).header("Authorization", bearer(publisher))
                .contentType("application/json").content("{}"))
                .andExpect(status().isConflict());
        assertThat(items.selectById(item.getId()).getStatus()).isEqualTo("active");

        mvc.perform(post("/api/items/" + item.getId() + "/renew")
                .header("Authorization", bearer(publisher))).andExpect(status().isOk());
        acceptApplication(applicationId, publisher);
        assertThat(items.selectById(item.getId()).getStatus()).isEqualTo("processing");

        Item storedExpired = item(publisher, "found");
        jdbc.update("UPDATE items SET status = 'expired' WHERE id = ?", storedExpired.getId());
        mvc.perform(post("/api/items/" + storedExpired.getId() + "/resolve")
                .header("Authorization", bearer(publisher))).andExpect(status().isOk());
        assertThat(items.selectById(storedExpired.getId()).getStatus()).isEqualTo("resolved");
    }

    @Test
    void publisherCanReadClosedApplicationHistoryAfterSoftDeletingAnItem() throws Exception {
        User publisher = user("authorized");
        User applicant = user("authorized");
        Item item = item(publisher, "found");
        long applicationId = submit(item, applicant);

        mvc.perform(delete("/api/items/" + item.getId())
                .header("Authorization", bearer(publisher))).andExpect(status().isOk());
        mvc.perform(get("/api/items/" + item.getId())).andExpect(status().isNotFound());
        mvc.perform(get("/api/applications/item/" + item.getId())
                .header("Authorization", bearer(publisher)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(applicationId))
                .andExpect(jsonPath("$[0].status").value("closed"));
        mvc.perform(get("/api/applications/item/" + item.getId())
                .header("Authorization", bearer(applicant))).andExpect(status().isForbidden());
        mvc.perform(get("/api/applications/my")
                .header("Authorization", bearer(applicant)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(applicationId))
                .andExpect(jsonPath("$[0].itemRemoved").value(true));
    }

    @Test
    void malformedApplicationBodiesReturnClientErrorsWithoutCreatingRecords() throws Exception {
        User applicant = user("authorized");
        for (String payload : List.of("{invalid-json", "null", "[]")) {
            mvc.perform(post("/api/applications")
                    .header("Authorization", bearer(applicant))
                    .contentType("application/json")
                    .content(payload))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.success").value(false));
        }
        mvc.perform(post("/api/applications")
                .header("Authorization", bearer(applicant))
                .contentType("text/plain")
                .content("{}"))
                .andExpect(status().isUnsupportedMediaType());
        mvc.perform(get("/api/items/search"))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/items/not-a-number")
                .header("Authorization", bearer(applicant)))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/applications")
                .header("Authorization", bearer(applicant)))
                .andExpect(status().isMethodNotAllowed());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM applications WHERE applicant_id = ?",
                Integer.class, applicant.getId())).isZero();
    }

    @Test
    void publicCommentRejectsMalformedFieldsAndProcessingItems() throws Exception {
        User publisher = user("authorized");
        User applicant = user("authorized");
        User commenter = user("authorized");
        Item item = item(publisher, "lost");
        String commentUrl = "/api/comments";
        String auth = bearer(commenter);

        mvc.perform(post(commentUrl).header("Authorization", auth).contentType("application/json")
                .content("{\"itemId\":\"" + item.getId() + "\",\"content\":\"线索\"}"))
                .andExpect(status().isBadRequest());
        mvc.perform(post(commentUrl).header("Authorization", auth).contentType("application/json")
                .content("{\"itemId\":" + item.getId() + ",\"content\":42}"))
                .andExpect(status().isBadRequest());

        acceptApplication(submit(item, applicant), publisher);
        mvc.perform(post(commentUrl).header("Authorization", auth).contentType("application/json")
                .content("{\"itemId\":" + item.getId() + ",\"content\":\"我看见它了\"}"))
                .andExpect(status().isBadRequest());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM comments WHERE item_id = ?", Integer.class,
                item.getId())).isZero();
    }

    @Test
    void rejectedCertificationClearsUserIdentityAndResubmissionClearsReview() throws Exception {
        User reviewer = user("authorized");
        jdbc.update("UPDATE users SET role = 'admin' WHERE id = ?", reviewer.getId());
        User applicant = user("unauthorized");
        byte[] png = com.example.lostfound.util.TestImages.png();
        String uploaded = mvc.perform(multipart("/api/assets").file(new MockMultipartFile(
                "file", "card.png", "image/png", png)).param("purpose", "certification")
                .header("Authorization", bearer(applicant)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        long assetId = new tools.jackson.databind.json.JsonMapper()
                .readTree(uploaded).path("assetId").asLong();

        mvc.perform(post("/api/auth/certification").header("Authorization", bearer(applicant))
                .contentType("application/json")
                .content("{\"realName\":\"张同学\",\"studentId\":\"20260001\","
                        + "\"cardPhotoAssetId\":\"" + assetId + "\"}"))
                .andExpect(status().isOk());
        Long certId = jdbc.queryForObject("SELECT id FROM certifications WHERE user_id = ?",
                Long.class, applicant.getId());
        mvc.perform(post("/api/auth/certification/" + certId + "/review")
                .header("Authorization", bearer(reviewer)).contentType("application/json")
                .content("{\"action\":\"reject\",\"reviewMsg\":\"照片模糊\"}"))
                .andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT real_name FROM users WHERE id = ?",
                String.class, applicant.getId())).isNull();
        assertThat(jdbc.queryForObject("SELECT student_id FROM users WHERE id = ?",
                String.class, applicant.getId())).isNull();
        mvc.perform(post("/api/auth/certification/" + certId + "/review")
                .header("Authorization", bearer(reviewer)).contentType("application/json")
                .content("{\"action\":\"accept\"}"))
                .andExpect(status().isConflict());

        mvc.perform(post("/api/auth/certification").header("Authorization", bearer(applicant))
                .contentType("application/json")
                .content("{\"realName\":\"张同学\",\"studentId\":\"20260002\","
                        + "\"cardPhotoAssetId\":\"" + assetId + "\"}"))
                .andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT status FROM certifications WHERE id = ?",
                String.class, certId)).isEqualTo("pending");
        assertThat(jdbc.queryForObject("SELECT reviewer_id FROM certifications WHERE id = ?",
                Long.class, certId)).isNull();
        assertThat(jdbc.queryForObject("SELECT review_msg FROM certifications WHERE id = ?",
                String.class, certId)).isNull();

        mvc.perform(post("/api/auth/certification/" + certId + "/review")
                .header("Authorization", bearer(reviewer)).contentType("application/json")
                .content("{\"action\":\"accept\"}"))
                .andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT status FROM users WHERE id = ?",
                String.class, applicant.getId())).isEqualTo("authorized");
        mvc.perform(post("/api/auth/certification").header("Authorization", bearer(applicant))
                .contentType("application/json")
                .content("{\"realName\":\"张同学\",\"studentId\":\"20260002\","
                        + "\"cardPhotoAssetId\":\"" + assetId + "\"}"))
                .andExpect(status().isConflict());
    }

    @Test
    void studentIdIsReservedForOnlyOneAccount() throws Exception {
        User holder = user("authorized");
        User applicant = user("unauthorized");
        String studentId = "S" + UUID.randomUUID().toString().substring(0, 12);
        jdbc.update("UPDATE users SET student_id = ? WHERE id = ?", studentId, holder.getId());
        byte[] png = com.example.lostfound.util.TestImages.png();
        String uploaded = mvc.perform(multipart("/api/assets").file(new MockMultipartFile(
                "file", "card.png", "image/png", png)).param("purpose", "certification")
                .header("Authorization", bearer(applicant)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        long assetId = new tools.jackson.databind.json.JsonMapper()
                .readTree(uploaded).path("assetId").asLong();

        mvc.perform(post("/api/auth/certification").header("Authorization", bearer(applicant))
                .contentType("application/json")
                .content("{\"realName\":\"李同学\",\"studentId\":\"" + studentId + "\","
                        + "\"cardPhotoAssetId\":\"" + assetId + "\"}"))
                .andExpect(status().isConflict());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM certifications WHERE user_id = ?",
                Integer.class, applicant.getId())).isZero();
        assertThatThrownBy(() -> jdbc.update("UPDATE users SET student_id = ? WHERE id = ?",
                studentId, applicant.getId()))
                .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
    }

    @Test
    void editPersistsManagedImagesAndTagsWithoutPublishingPhoneNumbers() throws Exception {
        User publisher = user("authorized");
        User stranger = user("authorized");
        Item item = item(publisher, "lost");
        jdbc.update("UPDATE items SET description = ? WHERE id = ?", "联系 13800000000", item.getId());
        mvc.perform(get("/api/items/" + item.getId())).andExpect(status().isOk())
                .andExpect(jsonPath("$.description").value("联系 [已隐藏联系方式]"));
        mvc.perform(get("/api/items/search").param("keyword", "测试物品"))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.not(
                        org.hamcrest.Matchers.containsString("13800000000"))));
        mvc.perform(post("/api/items").header("Authorization", bearer(publisher))
                .contentType("application/json")
                .content("{\"type\":\"lost\",\"title\":\"联系 13800000000\","
                        + "\"description\":\"蓝色\",\"locationName\":\"图书馆\"}"))
                .andExpect(status().isBadRequest());

        long firstAsset = uploadItemAsset(publisher);
        long secondAsset = uploadItemAsset(publisher);
        mvc.perform(put("/api/items/" + item.getId()).header("Authorization", bearer(publisher))
                .contentType("application/json")
                .content("{\"title\":\"蓝色水杯\",\"description\":\"杯盖有划痕\","
                        + "\"locationName\":\"北校区图书馆\",\"category\":\"生活用品\","
                        + "\"imageAssetIds\":[" + firstAsset + "," + secondAsset + "],"
                        + "\"tags\":[\"水杯\",\"蓝色\"]}"))
                .andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT images FROM items WHERE id = ?", String.class, item.getId()))
                .isEqualTo("[" + firstAsset + "," + secondAsset + "]");
        assertThat(jdbc.queryForObject("SELECT tags FROM items WHERE id = ?", String.class, item.getId()))
                .isEqualTo("[\"水杯\",\"蓝色\"]");
        mvc.perform(get("/api/items/" + item.getId())).andExpect(status().isOk())
                .andExpect(jsonPath("$.title").value("蓝色水杯"));
        mvc.perform(put("/api/items/" + item.getId()).header("Authorization", bearer(publisher))
                .contentType("application/json")
                .content("{\"tags\":[\"13800000000\"]}"))
                .andExpect(status().isBadRequest());
        long strangerAsset = uploadItemAsset(stranger);
        mvc.perform(put("/api/items/" + item.getId()).header("Authorization", bearer(publisher))
                .contentType("application/json")
                .content("{\"imageAssetIds\":[" + strangerAsset + "]}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void reopenClosesOldConversationAndAllowsNewApplications() throws Exception {
        User publisher = user("authorized");
        User applicant = user("authorized");
        User another = user("authorized");
        Item item = item(publisher, "lost");
        String application = mvc.perform(post("/api/applications").header("Authorization", bearer(applicant))
                .contentType("application/json")
                .content("{\"itemId\":" + item.getId() + ",\"content\":\"我见过它\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.application.type").value("help"))
                .andReturn().getResponse().getContentAsString();
        long id = new tools.jackson.databind.json.JsonMapper().readTree(application)
                .path("application").path("id").asLong();
        String handled = mvc.perform(post("/api/applications/" + id + "/handle")
                        .header("Authorization", bearer(publisher))
                        .contentType("application/json").content("{\"action\":\"accept\"}"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        long oldConversation = new tools.jackson.databind.json.JsonMapper().readTree(handled)
                .path("conversationId").asLong();
        mvc.perform(post("/api/items/" + item.getId() + "/reopen")
                .header("Authorization", bearer(another))).andExpect(status().isForbidden());
        mvc.perform(post("/api/items/" + item.getId() + "/reopen")
                .header("Authorization", bearer(publisher))).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT status FROM applications WHERE id = ?",
                String.class, id)).isEqualTo("closed");
        assertThat(jdbc.queryForObject("SELECT status FROM conversations WHERE id = ?",
                String.class, oldConversation)).isEqualTo("closed");
        assertThat(jdbc.queryForObject("SELECT status FROM items WHERE id = ?",
                String.class, item.getId())).isEqualTo("active");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM messages WHERE receiver_id = ? "
                        + "AND type = 'system_notice' AND title = '申请已关闭' AND content LIKE ?",
                Integer.class, applicant.getId(), "%" + item.getTitle() + "%")).isGreaterThan(0);

        // 本期规则：同一申请人对同一物品仍只有一条申请，重新开放后也不能再次申请。
        mvc.perform(post("/api/applications").header("Authorization", bearer(applicant))
                .contentType("application/json")
                .content("{\"itemId\":" + item.getId() + ",\"content\":\"重新开放后再申请\"}"))
                .andExpect(status().isBadRequest());

        String secondApplication = mvc.perform(post("/api/applications").header("Authorization", bearer(another))
                        .contentType("application/json")
                        .content("{\"itemId\":" + item.getId() + ",\"content\":\"新线索\"}"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        long secondId = new tools.jackson.databind.json.JsonMapper().readTree(secondApplication)
                .path("application").path("id").asLong();
        String secondHandled = mvc.perform(post("/api/applications/" + secondId + "/handle")
                        .header("Authorization", bearer(publisher))
                        .contentType("application/json").content("{\"action\":\"accept\"}"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        long newConversation = new tools.jackson.databind.json.JsonMapper().readTree(secondHandled)
                .path("conversationId").asLong();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM applications "
                        + "WHERE item_id = ? AND status = 'accepted'", Integer.class, item.getId()))
                .isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT status FROM applications WHERE id = ?",
                String.class, secondId)).isEqualTo("accepted");
        assertThat(jdbc.queryForObject("SELECT status FROM conversations WHERE id = ?",
                String.class, newConversation)).isEqualTo("open");
        assertThat(newConversation).isNotEqualTo(oldConversation);
    }

    @Test
    void acceptingOneApplicationClosesAnyOtherAcceptedApplicationAndOldConversation() throws Exception {
        User publisher = user("authorized");
        User staleApplicant = user("authorized");
        User pendingApplicant = user("authorized");
        Item item = item(publisher, "lost");

        jdbc.update("INSERT INTO applications (item_id, applicant_id, type, content, status, created_at) "
                        + "VALUES (?, ?, 'help', '异常遗留的已通过申请', 'accepted', NOW())",
                item.getId(), staleApplicant.getId());
        long staleApplication = jdbc.queryForObject("SELECT MAX(id) FROM applications "
                + "WHERE item_id = ? AND applicant_id = ?", Long.class, item.getId(), staleApplicant.getId());
        jdbc.update("INSERT INTO conversations (item_id, application_id, publisher_id, applicant_id, "
                        + "status, publisher_read_id, applicant_read_id, created_at) "
                        + "VALUES (?, ?, ?, ?, 'open', 0, 0, NOW())",
                item.getId(), staleApplication, publisher.getId(), staleApplicant.getId());

        long pendingApplication = submit(item, pendingApplicant);
        long newConversation = acceptApplication(pendingApplication, publisher);

        assertThat(jdbc.queryForObject("SELECT status FROM applications WHERE id = ?",
                String.class, staleApplication)).isEqualTo("closed");
        assertThat(jdbc.queryForObject("SELECT status FROM conversations WHERE id = ?",
                String.class, jdbc.queryForObject("SELECT id FROM conversations WHERE application_id = ?",
                        Long.class, staleApplication))).isEqualTo("closed");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM messages WHERE receiver_id = ? "
                        + "AND type = 'system_notice' AND title = '申请已关闭' AND content LIKE ?",
                Integer.class, staleApplicant.getId(), "%" + item.getTitle() + "%")).isGreaterThan(0);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM applications "
                        + "WHERE item_id = ? AND status = 'accepted'", Integer.class, item.getId()))
                .isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT status FROM conversations WHERE id = ?",
                String.class, newConversation)).isEqualTo("open");
    }

    @Test
    void resolveAndDeleteClosePendingApplicationsWithNotifications() throws Exception {
        User publisher = user("authorized");
        User first = user("authorized");
        User second = user("authorized");
        Item resolvedItem = item(publisher, "found");
        resolvedItem.setTitle("结案通知测试物品");
        jdbc.update("UPDATE items SET title = ? WHERE id = ?", resolvedItem.getTitle(), resolvedItem.getId());
        long firstApplication = submit(resolvedItem, first);
        long secondApplication = submit(resolvedItem, second);

        mvc.perform(post("/api/items/" + resolvedItem.getId() + "/resolve")
                .header("Authorization", bearer(publisher))).andExpect(status().isOk());

        assertThat(jdbc.queryForObject("SELECT status FROM applications WHERE id = ?",
                String.class, firstApplication)).isEqualTo("closed");
        assertThat(jdbc.queryForObject("SELECT status FROM applications WHERE id = ?",
                String.class, secondApplication)).isEqualTo("closed");
        assertApplicantClosedNotice(first, resolvedItem);
        assertApplicantClosedNotice(second, resolvedItem);

        Item deletedItem = item(publisher, "lost");
        deletedItem.setTitle("删除通知测试物品");
        jdbc.update("UPDATE items SET title = ? WHERE id = ?", deletedItem.getTitle(), deletedItem.getId());
        long deletedApplication = submit(deletedItem, first);
        mvc.perform(delete("/api/items/" + deletedItem.getId())
                .header("Authorization", bearer(publisher))).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT status FROM applications WHERE id = ?",
                String.class, deletedApplication)).isEqualTo("closed");
        assertApplicantClosedNotice(first, deletedItem);
    }

    private void assertApplicantClosedNotice(User applicant, Item item) {
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM messages WHERE receiver_id = ? "
                        + "AND type = 'system_notice' AND title = '申请已关闭' AND content LIKE ?",
                Integer.class, applicant.getId(), "%" + item.getTitle() + "%")).isGreaterThan(0);
    }

    @Test
    void detailMasksPhoneInLegacyCategoryAndTreatsMissingStatusAsNotFound() throws Exception {
        User publisher = user("authorized");
        Item item = item(publisher, "lost");
        jdbc.update("UPDATE items SET title = ?, category = ? WHERE id = ?",
                "分类遮掩样例", "13800000000", item.getId());

        mvc.perform(get("/api/items/" + item.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.category").value("[已隐藏联系方式]"))
                .andExpect(content().string(org.hamcrest.Matchers.not(
                        org.hamcrest.Matchers.containsString("13800000000"))));

        Item missingStatus = item(publisher, "lost");
        jdbc.update("UPDATE items SET status = NULL WHERE id = ?", missingStatus.getId());
        mvc.perform(get("/api/items/" + missingStatus.getId()))
                .andExpect(status().isNotFound());
    }

    @Test
    void notificationPagesOrderSameSecondMessagesByIdWithoutDuplicates() throws Exception {
        User receiver = user("authorized");
        for (int index = 0; index < 3; index++) {
            jdbc.update("INSERT INTO messages (receiver_id, type, title, content, is_read, created_at) "
                            + "VALUES (?, 'system_notice', ?, ?, FALSE, '2026-01-01 12:00:00')",
                    receiver.getId(), "同秒通知" + index, "内容" + index);
        }
        List<Long> ids = jdbc.queryForList("SELECT id FROM messages WHERE receiver_id = ? ORDER BY id",
                Long.class, receiver.getId());
        assertThat(ids).hasSize(3);

        var mapper = new tools.jackson.databind.json.JsonMapper();
        var firstPage = mapper.readTree(mvc.perform(get("/api/messages")
                        .param("page", "1").param("pageSize", "2")
                        .header("Authorization", bearer(receiver)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        var secondPage = mapper.readTree(mvc.perform(get("/api/messages")
                        .param("page", "2").param("pageSize", "2")
                        .header("Authorization", bearer(receiver)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        List<Long> paged = new ArrayList<>();
        firstPage.path("messages").forEach(message -> paged.add(message.path("id").asLong()));
        secondPage.path("messages").forEach(message -> paged.add(message.path("id").asLong()));

        assertThat(firstPage.path("total").asLong()).isEqualTo(3);
        assertThat(secondPage.path("total").asLong()).isEqualTo(3);
        assertThat(paged).containsExactly(ids.get(2), ids.get(1), ids.get(0));
    }

    @Test
    void privatePhotoAndAiBoundary() throws Exception {
        User owner = user("authorized");
        User stranger = user("authorized");
        User unverified = user("unauthorized");
        byte[] png = com.example.lostfound.util.TestImages.png();
        mvc.perform(multipart("/api/assets").file(new MockMultipartFile(
                "file", "item.png", "image/png", png)).param("purpose", "item")
                .header("Authorization", bearer(unverified)))
                .andExpect(status().isForbidden());
        String uploaded = mvc.perform(multipart("/api/assets").file(new MockMultipartFile(
                "file", "card.png", "image/png", png)).param("purpose", "certification")
                .header("Authorization", bearer(owner)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        long assetId = new tools.jackson.databind.json.JsonMapper().readTree(uploaded).path("assetId").asLong();
        mvc.perform(get("/api/assets/" + assetId + "/content")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/assets/" + assetId + "/content").header("Authorization", bearer(stranger)))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/assets/" + assetId + "/content").header("Authorization", bearer(owner)))
                .andExpect(status().isOk());
        mvc.perform(post("/api/items").header("Authorization", bearer(owner))
                .contentType("application/json")
                .content("{\"type\":\"lost\",\"title\":\"书\",\"description\":\"蓝色\","
                        + "\"locationName\":\"图书馆\",\"imageAssetIds\":[" + assetId + "]}"))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/api/ai/recognize").header("Authorization", bearer(owner))
                .contentType("application/json").content("{\"imageUrl\":\"https://example.com/a.png\"}"))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/api/ai/recognize").header("Authorization", bearer(stranger))
                .contentType("application/json").content("{\"assetId\":" + assetId + "}"))
                .andExpect(status().isBadRequest());
        String itemUpload = mvc.perform(multipart("/api/assets").file(new MockMultipartFile(
                "file", "item.png", "image/png", png)).param("purpose", "item")
                .header("Authorization", bearer(owner)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        long itemAssetId = new tools.jackson.databind.json.JsonMapper()
                .readTree(itemUpload).path("assetId").asLong();
        mvc.perform(post("/api/ai/recognize").header("Authorization", bearer(stranger))
                .contentType("application/json").content("{\"assetId\":" + itemAssetId + "}"))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/api/ai/recognize").header("Authorization", bearer(owner))
                .contentType("application/json").content("{\"assetId\":" + itemAssetId + "}"))
                .andExpect(status().isServiceUnavailable());
        for (int i = 0; i < 5; i++) assertThat(aiUsage.tryConsume(owner.getId())).isTrue();
        assertThat(aiUsage.tryConsume(owner.getId())).isFalse();
    }

    @Test
    void onlyOneConcurrentApprovalSucceeds() throws Exception {
        User publisher = user("authorized");
        User a = user("authorized");
        User b = user("authorized");
        Item item = item(publisher, "found");
        long first = submit(item, a);
        long second = submit(item, b);
        CountDownLatch start = new CountDownLatch(1);
        var pool = Executors.newFixedThreadPool(2);
        try {
            var firstResult = pool.submit(() -> approve(first, publisher, start));
            var secondResult = pool.submit(() -> approve(second, publisher, start));
            start.countDown();
            int one = firstResult.get(30, TimeUnit.SECONDS);
            int two = secondResult.get(30, TimeUnit.SECONDS);
            assertThat(List.of(one, two)).containsExactlyInAnyOrder(200, 409);
        } finally {
            pool.shutdownNow();
        }
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM conversations WHERE item_id = ?",
                Integer.class, item.getId())).isEqualTo(1);
    }

    private int approve(long id, User publisher, CountDownLatch start) throws Exception {
        start.await();
        return mvc.perform(post("/api/applications/" + id + "/handle")
                .header("Authorization", bearer(publisher)).contentType("application/json")
                .content("{\"action\":\"accept\"}")).andReturn().getResponse().getStatus();
    }

    private long submit(Item item, User applicant) throws Exception {
        String result = mvc.perform(post("/api/applications").header("Authorization", bearer(applicant))
                .contentType("application/json")
                .content("{\"itemId\":" + item.getId() + ",\"content\":\"我的物品\"}"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return new tools.jackson.databind.json.JsonMapper().readTree(result).path("application").path("id").asLong();
    }

    private long acceptApplication(long applicationId, User publisher) throws Exception {
        String result = mvc.perform(post("/api/applications/" + applicationId + "/handle")
                .header("Authorization", bearer(publisher)).contentType("application/json")
                .content("{\"action\":\"accept\"}"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return new tools.jackson.databind.json.JsonMapper().readTree(result).path("conversationId").asLong();
    }

    private User user(String status) {
        User user = new User();
        user.setOpenid("test-" + UUID.randomUUID());
        user.setNickname("Test");
        user.setStatus(status);
        user.setRole("user");
        users.insert(user);
        return user;
    }

    private long uploadItemAsset(User owner) throws Exception {
        byte[] png = com.example.lostfound.util.TestImages.png();
        String uploaded = mvc.perform(multipart("/api/assets").file(new MockMultipartFile(
                "file", "item.png", "image/png", png)).param("purpose", "item")
                .header("Authorization", bearer(owner)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return new tools.jackson.databind.json.JsonMapper().readTree(uploaded).path("assetId").asLong();
    }

    private Item item(User publisher, String type) {
        Item item = new Item();
        item.setPublisherId(publisher.getId());
        item.setType(type);
        item.setTitle("测试物品");
        item.setDescription("特征");
        item.setLocationName("北校区图书馆");
        item.setImages("[]");
        item.setTags("[]");
        item.setStatus("active");
        item.setCreatedAt(LocalDateTime.now());
        item.setExpireAt(LocalDateTime.now().plusDays(7));
        items.insert(item);
        return item;
    }

    private String bearer(User user) { return "Bearer " + jwt.generateToken(user.getId()); }
}

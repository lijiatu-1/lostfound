package com.example.lostfound.config;

import com.example.lostfound.entity.Application;
import com.example.lostfound.entity.Conversation;
import com.example.lostfound.entity.Item;
import com.example.lostfound.mapper.ApplicationMapper;
import com.example.lostfound.mapper.ConversationMapper;
import com.example.lostfound.mapper.ItemMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;

import java.nio.file.Path;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * dev 演示数据兜底：发现页为空时只续期原始演示帖，且可重复启动。
 * 使用隔离 MySQL，不读取本机开发库。
 */
@SpringBootTest
@ActiveProfiles("dev")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@Testcontainers(disabledWithoutDocker = true)
@Timeout(120)
class DevDemoDataRefreshIntegrationTest {

    @Container
    static final MySQLContainer MYSQL = new MySQLContainer("mysql:8.0");

    private static final List<Seed> REFRESHABLE_SEEDS = List.of(
            new Seed("mock_openid_demo", "lost", "苹果AirPods Pro蓝牙耳机",
                    "白色充电盒，左耳耳机丢失，在图书馆自习时发现不见。耳机是上周刚买的，充电盒上有轻微划痕。",
                    "图书馆三楼自习室"),
            new Seed("mock_openid_demo", "lost", "华为Mate40手机",
                    "黑色手机，带蓝色手机壳，屏幕右上角有轻微裂痕。",
                    "一食堂二楼"),
            new Seed("mock_openid_user2", "lost", "学生证",
                    "计算机学院学生证，姓名李四。在教学楼A栋丢失。",
                    "教学楼A栋"),
            new Seed("mock_openid_user2", "found", "蓝色钱包",
                    "在体育馆门口捡到蓝色钱包一个，内有现金和银行卡。",
                    "体育馆门口"),
            new Seed("mock_openid_demo", "found", "小米充电宝",
                    "白色充电宝，10000mAh，在图书馆一楼捡到。",
                    "图书馆一楼"),
            new Seed("mock_openid_user2", "found", "雨伞",
                    "深蓝色长柄雨伞，在教学楼B栋一楼大厅捡到。",
                    "教学楼B栋"),
            new Seed("mock_openid_user2", "found", "水杯",
                    "粉色保温杯，在教室最后一排捡到。",
                    "教学楼C栋301")
    );

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry properties) {
        properties.add("spring.datasource.url", MYSQL::getJdbcUrl);
        properties.add("spring.datasource.username", MYSQL::getUsername);
        properties.add("spring.datasource.password", MYSQL::getPassword);
        properties.add("jwt.secret", () -> UUID.randomUUID() + UUID.randomUUID().toString());
        properties.add("app.public-api-base-url", () -> "http://localhost:8080/api");
        properties.add("media.upload-dir", () -> Path.of("target/test-media-dev-refresh")
                .toAbsolutePath().toString());
    }

    @Autowired DataInitializer initializer;
    @Autowired ItemMapper items;
    @Autowired ApplicationMapper applications;
    @Autowired ConversationMapper conversations;
    @Autowired JdbcTemplate jdbc;

    /** 每项测试从全新种子数据开始，避免上一条测试的状态或重复行影响下一条。 */
    @BeforeEach
    void resetDemoData() {
        for (String table : List.of("chat_messages", "conversations", "applications",
                "comments", "messages", "certifications", "ai_usage", "items", "users")) {
            jdbc.update("DELETE FROM " + table);
        }
        initializer.run();
    }

    @Test
    void refreshRestoresOnlyOriginalSeedPostsWhenDiscoveryIsEmpty() {
        LocalDateTime now = LocalDateTime.now();
        expireAllDiscoverableItems(now);
        jdbc.update("UPDATE items SET status = 'deleted' WHERE publisher_id = ? AND title = ?",
                userId("mock_openid_demo"), "U盘");
        Item userItem = expiredUserItem("mock_openid_demo", "用户后来发布的演示测试物品", now);

        initializer.run();

        List<Map<String, Object>> active = jdbc.queryForList(
                "SELECT i.id, i.title, i.status, i.created_at, i.expire_at FROM items i "
                        + "WHERE i.status = 'active' AND i.expire_at > ?", Timestamp.valueOf(now));
        assertThat(active).hasSize(REFRESHABLE_SEEDS.size());
        for (Seed seed : REFRESHABLE_SEEDS) {
            Map<String, Object> row = seedRow(seed);
            assertThat(row.get("status")).isEqualTo("active");
            LocalDateTime expireAt = (LocalDateTime) row.get("expire_at");
            LocalDateTime createdAt = (LocalDateTime) row.get("created_at");
            assertThat(expireAt).isAfter(now.plusDays(6));
            assertThat(createdAt).isAfter(now.minusDays(3)).isBefore(now.plusSeconds(1));
        }

        assertThat(statusOfTitle("mock_openid_demo", "U盘")).isEqualTo("deleted");
        assertThat(statusOfTitle("mock_openid_user2", "篮球")).isEqualTo("resolved");
        Map<String, Object> untouched = jdbc.queryForMap(
                "SELECT status, created_at FROM items WHERE id = ?", userItem.getId());
        assertThat(untouched.get("status")).isEqualTo("expired");
        assertThat(untouched.get("created_at")).isEqualTo(userItem.getCreatedAt());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM users", Long.class)).isEqualTo(3L);
        assertThat(jdbc.queryForObject("SELECT role FROM users WHERE openid = ?",
                String.class, "mock_openid_demo")).isEqualTo("admin");
        assertThat(jdbc.queryForObject("SELECT status FROM users WHERE openid = ?",
                String.class, "mock_openid_user2")).isEqualTo("authorized");

        // 可重复启动：已有可见物品时不再平移时间或改变状态。
        Map<String, LocalDateTime> before = seedCreatedAt();
        initializer.run();
        assertThat(seedCreatedAt()).isEqualTo(before);
        assertThat(jdbc.queryForObject(
                "SELECT COUNT(*) FROM items WHERE status = 'active' AND expire_at > ?",
                Long.class, Timestamp.valueOf(LocalDateTime.now()))).isEqualTo((long) REFRESHABLE_SEEDS.size());
    }

    @Test
    void refreshIsSkippedWhenAnyValidActiveItemExists() {
        LocalDateTime now = LocalDateTime.now();
        expireAllDiscoverableItems(now);
        Item activeUserItem = new Item();
        activeUserItem.setPublisherId(userId("mock_openid_demo"));
        activeUserItem.setType("lost");
        activeUserItem.setTitle("用户自己的有效物品");
        activeUserItem.setDescription("已有正常发布的物品");
        activeUserItem.setLocationName("北校区");
        activeUserItem.setImages("[]");
        activeUserItem.setTags("[]");
        activeUserItem.setStatus("active");
        activeUserItem.setCreatedAt(now.minusMinutes(10));
        activeUserItem.setExpireAt(now.plusDays(7));
        items.insert(activeUserItem);

        Map<String, String> seedStatusBefore = seedStatus();
        initializer.run();

        assertThat(seedStatus()).isEqualTo(seedStatusBefore);
        assertThat(seedStatus().values()).containsOnly("expired");
        assertThat(jdbc.queryForObject(
                "SELECT COUNT(*) FROM items WHERE status = 'active' AND expire_at > ?",
                Long.class, Timestamp.valueOf(now))).isEqualTo(1L);
        assertThat(jdbc.queryForObject("SELECT status FROM items WHERE id = ?",
                String.class, activeUserItem.getId())).isEqualTo("active");
    }

    @Test
    void refreshLeavesDeletedResolvedAndProcessingSeedsUntouched() {
        LocalDateTime now = LocalDateTime.now();
        expireAllDiscoverableItems(now);
        Seed deletedSeed = REFRESHABLE_SEEDS.get(0);
        Seed resolvedSeed = REFRESHABLE_SEEDS.get(1);
        Seed processingSeed = REFRESHABLE_SEEDS.get(2);
        LocalDateTime deletedAt = now.minusDays(5).withNano(0);
        LocalDateTime resolvedAt = now.minusDays(4).withNano(0);
        LocalDateTime processingAt = now.minusDays(3).withNano(0);
        setSeedState(deletedSeed, "deleted", deletedAt);
        setSeedState(resolvedSeed, "resolved", resolvedAt);
        setSeedState(processingSeed, "processing", processingAt);

        long processingItemId = seedId(processingSeed);
        long publisherId = userId(processingSeed.openid());
        long applicantId = userId("mock_openid_demo");
        Application application = new Application();
        application.setItemId(processingItemId);
        application.setApplicantId(applicantId);
        application.setType("help");
        application.setContent("处理中的演示申请");
        application.setStatus("accepted");
        application.setCreatedAt(now.minusMinutes(5));
        applications.insert(application);
        Conversation conversation = new Conversation();
        conversation.setItemId(processingItemId);
        conversation.setApplicationId(application.getId());
        conversation.setPublisherId(publisherId);
        conversation.setApplicantId(applicantId);
        conversation.setStatus("open");
        conversation.setPublisherReadId(0L);
        conversation.setApplicantReadId(0L);
        conversation.setCreatedAt(now.minusMinutes(5));
        conversations.insert(conversation);

        initializer.run();

        assertSeedUntouched(deletedSeed, "deleted", deletedAt);
        assertSeedUntouched(resolvedSeed, "resolved", resolvedAt);
        assertSeedUntouched(processingSeed, "processing", processingAt);
        assertThat(jdbc.queryForObject("SELECT status FROM applications WHERE id = ?",
                String.class, application.getId())).isEqualTo("accepted");
        assertThat(jdbc.queryForObject("SELECT status FROM conversations WHERE id = ?",
                String.class, conversation.getId())).isEqualTo("open");
        for (Seed seed : REFRESHABLE_SEEDS.subList(3, REFRESHABLE_SEEDS.size())) {
            assertThat(seedRow(seed).get("status")).as(seed.title()).isEqualTo("active");
        }
        assertThat(discoverableCount(now)).isEqualTo(4L);
    }

    @Test
    void refreshDoesNotTouchUserItemWithSamePublisherAndTitleButDifferentSeedText() {
        LocalDateTime now = LocalDateTime.now();
        expireAllDiscoverableItems(now);
        Seed seed = REFRESHABLE_SEEDS.get(6);
        Item userItem = new Item();
        userItem.setPublisherId(userId(seed.openid()));
        userItem.setType(seed.type());
        userItem.setTitle(seed.title());
        userItem.setDescription("用户自己填写的不同描述");
        userItem.setLocationName("用户自己填写的地点");
        userItem.setImages("[]");
        userItem.setTags("[]");
        userItem.setStatus("expired");
        userItem.setCreatedAt(now.minusDays(4).withNano(0));
        userItem.setExpireAt(now.minusDays(1));
        items.insert(userItem);

        initializer.run();

        assertThat(seedRow(seed).get("status")).isEqualTo("active");
        Map<String, Object> untouched = jdbc.queryForMap(
                "SELECT status, created_at FROM items WHERE id = ?", userItem.getId());
        assertThat(untouched.get("status")).isEqualTo("expired");
        assertThat(untouched.get("created_at")).isEqualTo(userItem.getCreatedAt());
        assertThat(discoverableCount(now)).isEqualTo((long) REFRESHABLE_SEEDS.size());
    }

    @Test
    void refreshSkipsSeedWhoseExactIdentityMatchesMoreThanOneRow() {
        LocalDateTime now = LocalDateTime.now();
        expireAllDiscoverableItems(now);
        Seed seed = REFRESHABLE_SEEDS.get(5);
        long seedItemId = seedId(seed);
        long publisherId = userId(seed.openid());
        Map<String, Object> seedBefore = seedRow(seed);
        LocalDateTime seedCreatedAt = (LocalDateTime) seedBefore.get("created_at");
        jdbc.update("INSERT INTO items (publisher_id, type, category, title, description, location_name, "
                        + "images, tags, status, created_at, expire_at) "
                        + "SELECT publisher_id, type, category, title, description, location_name, "
                        + "images, tags, 'expired', created_at, expire_at FROM items WHERE id = ?",
                seedItemId);
        long duplicateId = jdbc.queryForObject(
                "SELECT MAX(id) FROM items WHERE publisher_id = ? AND title = ?",
                Long.class, publisherId, seed.title());
        List<Map<String, Object>> duplicated = seedRows(seed);
        assertThat(duplicated).hasSize(2);

        initializer.run();

        List<Map<String, Object>> after = seedRows(seed);
        assertThat(after).hasSize(2);
        assertThat(after).allSatisfy(row -> {
            assertThat(row.get("status")).isEqualTo("expired");
            assertThat(row.get("created_at")).isEqualTo(seedCreatedAt);
        });
        assertThat(jdbc.queryForObject("SELECT status FROM items WHERE id = ?",
                String.class, duplicateId)).isEqualTo("expired");
        for (Seed other : REFRESHABLE_SEEDS) {
            if (!other.title().equals(seed.title())) {
                assertThat(seedRow(other).get("status")).as(other.title()).isEqualTo("active");
            }
        }
        assertThat(discoverableCount(now)).isEqualTo(6L);
    }

    private void expireAllDiscoverableItems(LocalDateTime now) {
        jdbc.update("UPDATE items SET status = 'expired', expire_at = ? WHERE status = 'active'",
                Timestamp.valueOf(now.minusDays(1)));
    }

    private void setSeedState(Seed seed, String status, LocalDateTime createdAt) {
        jdbc.update("UPDATE items SET status = ?, created_at = ?, expire_at = ? WHERE id = ?",
                status, Timestamp.valueOf(createdAt), Timestamp.valueOf(createdAt.plusDays(7)),
                seedId(seed));
    }

    private void assertSeedUntouched(Seed seed, String status, LocalDateTime createdAt) {
        Map<String, Object> row = seedRow(seed);
        assertThat(row.get("status")).as(seed.title()).isEqualTo(status);
        assertThat(row.get("created_at")).as(seed.title()).isEqualTo(createdAt);
    }

    private long discoverableCount(LocalDateTime now) {
        return jdbc.queryForObject(
                "SELECT COUNT(*) FROM items WHERE status = 'active' AND expire_at > ?",
                Long.class, Timestamp.valueOf(now));
    }

    private Item expiredUserItem(String publisherOpenid, String title, LocalDateTime now) {
        Item item = new Item();
        item.setPublisherId(userId(publisherOpenid));
        item.setType("lost");
        item.setTitle(title);
        item.setDescription("非种子数据");
        item.setLocationName("北校区");
        item.setImages("[]");
        item.setTags("[]");
        item.setStatus("expired");
        item.setCreatedAt(now.minusDays(4).withNano(0));
        item.setExpireAt(now.minusDays(1));
        items.insert(item);
        return item;
    }

    private Long userId(String openid) {
        return jdbc.queryForObject("SELECT id FROM users WHERE openid = ?", Long.class, openid);
    }

    private long seedId(Seed seed) {
        return ((Number) seedRow(seed).get("id")).longValue();
    }

    private Map<String, Object> seedRow(Seed seed) {
        List<Map<String, Object>> rows = seedRows(seed);
        assertThat(rows).as("exact seed identity must be unique: %s", seed.title()).hasSize(1);
        return rows.get(0);
    }

    private List<Map<String, Object>> seedRows(Seed seed) {
        return jdbc.queryForList("SELECT i.id, i.status, i.created_at, i.expire_at FROM items i "
                        + "JOIN users u ON u.id = i.publisher_id "
                        + "WHERE u.openid = ? AND i.type = ? AND i.title = ? "
                        + "AND i.description = ? AND i.location_name = ? ORDER BY i.id",
                seed.openid(), seed.type(), seed.title(), seed.description(), seed.locationName());
    }

    private String statusOfTitle(String openid, String title) {
        List<String> statuses = jdbc.queryForList("SELECT i.status FROM items i "
                + "JOIN users u ON u.id = i.publisher_id WHERE u.openid = ? AND i.title = ?",
                String.class, openid, title);
        assertThat(statuses).hasSize(1);
        return statuses.get(0);
    }

    private Map<String, String> seedStatus() {
        return REFRESHABLE_SEEDS.stream().collect(Collectors.toMap(
                Seed::title, seed -> (String) seedRow(seed).get("status")));
    }

    private Map<String, LocalDateTime> seedCreatedAt() {
        return REFRESHABLE_SEEDS.stream().collect(Collectors.toMap(
                Seed::title, seed -> (LocalDateTime) seedRow(seed).get("created_at")));
    }

    private record Seed(String openid, String type, String title,
                        String description, String locationName) {
    }
}

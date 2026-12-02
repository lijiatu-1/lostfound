package com.example.lostfound.config;

import com.example.lostfound.entity.Item;
import com.example.lostfound.mapper.ItemMapper;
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

    private static final List<String[]> REFRESHABLE_SEEDS = List.of(
            new String[]{"mock_openid_demo", "苹果AirPods Pro蓝牙耳机"},
            new String[]{"mock_openid_demo", "华为Mate40手机"},
            new String[]{"mock_openid_user2", "学生证"},
            new String[]{"mock_openid_user2", "蓝色钱包"},
            new String[]{"mock_openid_demo", "小米充电宝"},
            new String[]{"mock_openid_user2", "雨伞"},
            new String[]{"mock_openid_user2", "水杯"}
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
    @Autowired JdbcTemplate jdbc;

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
        for (String[] seed : REFRESHABLE_SEEDS) {
            List<Map<String, Object>> rows = seedRows(seed[0], seed[1]);
            assertThat(rows).as("seed %s/%s must be unique", seed[0], seed[1]).hasSize(1);
            Map<String, Object> row = rows.get(0);
            assertThat(row.get("status")).isEqualTo("active");
            LocalDateTime expireAt = (LocalDateTime) row.get("expire_at");
            LocalDateTime createdAt = (LocalDateTime) row.get("created_at");
            assertThat(expireAt).isAfter(now.plusDays(6));
            assertThat(createdAt).isAfter(now.minusDays(3)).isBefore(now.plusSeconds(1));
        }

        assertThat(statusOf("mock_openid_demo", "U盘")).isEqualTo("deleted");
        assertThat(statusOf("mock_openid_user2", "篮球")).isEqualTo("resolved");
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

    private void expireAllDiscoverableItems(LocalDateTime now) {
        jdbc.update("UPDATE items SET status = 'expired', expire_at = ? WHERE status = 'active'",
                Timestamp.valueOf(now.minusDays(1)));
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

    private String statusOf(String openid, String title) {
        List<Map<String, Object>> rows = seedRows(openid, title);
        assertThat(rows).hasSize(1);
        return (String) rows.get(0).get("status");
    }

    private List<Map<String, Object>> seedRows(String openid, String title) {
        return jdbc.queryForList("SELECT i.id, i.status, i.created_at, i.expire_at FROM items i "
                + "JOIN users u ON u.id = i.publisher_id WHERE u.openid = ? AND i.title = ?", openid, title);
    }

    private Map<String, String> seedStatus() {
        return REFRESHABLE_SEEDS.stream().collect(Collectors.toMap(
                seed -> seed[0] + "/" + seed[1], seed -> statusOf(seed[0], seed[1])));
    }

    private Map<String, LocalDateTime> seedCreatedAt() {
        return REFRESHABLE_SEEDS.stream().collect(Collectors.toMap(
                seed -> seed[0] + "/" + seed[1],
                seed -> (LocalDateTime) seedRows(seed[0], seed[1]).get(0).get("created_at")));
    }
}

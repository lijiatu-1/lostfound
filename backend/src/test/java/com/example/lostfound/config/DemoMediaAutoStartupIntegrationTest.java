package com.example.lostfound.config;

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
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 不手工调用 initializer：验证全新库首次 dev 启动时，种子初始化确实先于
 * 演示图片初始化执行，并自动为 7 条可见演示帖关联图片。
 */
@SpringBootTest
@ActiveProfiles("dev")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@Testcontainers(disabledWithoutDocker = true)
@Timeout(120)
class DemoMediaAutoStartupIntegrationTest {

    @Container
    static final MySQLContainer MYSQL = new MySQLContainer("mysql:8.0");
    private static final Path MEDIA_ROOT = Path.of("target/test-media-demo-auto")
            .toAbsolutePath().normalize();

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry properties) {
        properties.add("spring.datasource.url", MYSQL::getJdbcUrl);
        properties.add("spring.datasource.username", MYSQL::getUsername);
        properties.add("spring.datasource.password", MYSQL::getPassword);
        properties.add("jwt.secret", () -> UUID.randomUUID() + UUID.randomUUID().toString());
        properties.add("app.public-api-base-url", () -> "http://localhost:8080/api");
        properties.add("media.upload-dir", MEDIA_ROOT::toString);
    }

    @Autowired JdbcTemplate jdbc;
    @Autowired JsonMapper json;

    @Test
    void freshDevStartupSeedsThenAttachesDemoImages() throws Exception {
        List<Map<String, Object>> items = jdbc.queryForList(
                "SELECT id, images FROM items WHERE status = 'active' ORDER BY id");
        assertThat(items).hasSize(7);
        for (Map<String, Object> item : items) {
            JsonNode refs = json.readTree((String) item.get("images"));
            assertThat(refs.isArray() && refs.size() == 1)
                    .as("item %s should have exactly one demo image", item.get("id")).isTrue();
            long assetId = refs.get(0).asLong();
            assertThat(assetId).isPositive();
            Map<String, Object> asset = jdbc.queryForMap(
                    "SELECT storage_key FROM media_assets WHERE id = ?", assetId);
            assertThat(Files.isRegularFile(MEDIA_ROOT.resolve((String) asset.get("storage_key"))))
                    .as("demo media file for item %s", item.get("id")).isTrue();
        }
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM media_assets", Long.class)).isEqualTo(7L);
    }
}

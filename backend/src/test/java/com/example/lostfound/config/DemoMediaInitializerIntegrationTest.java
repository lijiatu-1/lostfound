package com.example.lostfound.config;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * dev 演示图片：全新库自动补图、公开读取、幂等复用、已有图片不覆盖。
 * 使用隔离 MySQL 与 target 下的临时媒体目录，不读取本机 example_db。
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("dev")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@Testcontainers(disabledWithoutDocker = true)
@Timeout(120)
class DemoMediaInitializerIntegrationTest {

    @Container
    static final MySQLContainer MYSQL = new MySQLContainer("mysql:8.0");
    private static final Path MEDIA_ROOT = Path.of("target/test-media-demo-media")
            .toAbsolutePath().normalize();
    private static final Set<String> EXPECTED_STORAGE_KEYS = Set.of(
            "demo/airpods.jpg", "demo/mate40.jpg", "demo/student-card.jpg",
            "demo/wallet.jpg", "demo/power-bank.jpg", "demo/umbrella.jpg",
            "demo/water-bottle.jpg");

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry properties) {
        properties.add("spring.datasource.url", MYSQL::getJdbcUrl);
        properties.add("spring.datasource.username", MYSQL::getUsername);
        properties.add("spring.datasource.password", MYSQL::getPassword);
        properties.add("jwt.secret", () -> UUID.randomUUID() + UUID.randomUUID().toString());
        properties.add("app.public-api-base-url", () -> "http://localhost:8080/api");
        properties.add("media.upload-dir", MEDIA_ROOT::toString);
    }

    @Autowired DataInitializer dataInitializer;
    @Autowired DemoMediaInitializer demoMediaInitializer;
    @Autowired JdbcTemplate jdbc;
    @Autowired MockMvc mvc;
    @Autowired JsonMapper json;

    @BeforeEach
    void resetDemoDataAndMedia() {
        for (String table : List.of("chat_messages", "conversations", "applications",
                "comments", "messages", "certifications", "ai_usage", "media_assets",
                "items", "users")) {
            jdbc.update("DELETE FROM " + table);
        }
        deleteDemoFiles();
        dataInitializer.run();
        demoMediaInitializer.run();
    }

    @Test
    void freshDevDatabaseLinksOnePublicAssetToEachVisibleDemoPost() throws Exception {
        List<Map<String, Object>> items = visibleItems();
        assertThat(items).hasSize(7);
        for (Map<String, Object> item : items) {
            long itemId = ((Number) item.get("id")).longValue();
            long assetId = singleImageAssetId((String) item.get("images"));
            Map<String, Object> asset = jdbc.queryForMap(
                    "SELECT * FROM media_assets WHERE id = ?", assetId);
            assertThat(asset.get("owner_id")).isEqualTo(item.get("publisher_id"));
            assertThat(asset.get("purpose")).isEqualTo("item");
            assertThat(asset.get("is_public")).isEqualTo(true);
            assertThat(asset.get("content_type")).isEqualTo("image/jpeg");
            assertThat(((Number) asset.get("size_bytes")).longValue()).isPositive();
            assertThat(asset.get("width")).isEqualTo(1024);
            assertThat(asset.get("height")).isEqualTo(960);

            Path file = MEDIA_ROOT.resolve((String) asset.get("storage_key"));
            assertThat(file).as("asset file for item %s", itemId).isRegularFile();
            assertThat(Files.size(file)).isEqualTo(((Number) asset.get("size_bytes")).longValue());

            mvc.perform(get("/api/assets/{id}/content", assetId))
                    .andExpect(status().isOk())
                    .andExpect(content().contentType("image/jpeg"))
                    .andExpect(result -> assertThat(result.getResponse().getContentAsByteArray())
                            .isNotEmpty());
        }
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM media_assets", Long.class)).isEqualTo(7L);
        assertThat(jdbc.queryForList("SELECT storage_key FROM media_assets", String.class))
                .containsExactlyInAnyOrderElementsOf(EXPECTED_STORAGE_KEYS);

        String feedBody = mvc.perform(get("/api/items"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        JsonNode feed = json.readTree(feedBody);
        assertThat(feed.path("total").asLong()).isEqualTo(7);
        for (JsonNode item : feed.path("items")) {
            JsonNode refs = json.readTree(item.path("images").asString());
            assertThat(refs.size()).isEqualTo(1);
            assertThat(refs.get(0).asLong()).isPositive();
        }
    }

    @Test
    void secondRunReusesTheSameAssetIdsAndDoesNotCopyFilesAgain() throws Exception {
        Map<Long, String> imagesBefore = itemImages();
        List<Long> assetsBefore = jdbc.queryForList(
                "SELECT id FROM media_assets ORDER BY id", Long.class);
        Map<Path, java.nio.file.attribute.FileTime> modifiedBefore = demoFileTimes();

        dataInitializer.run();
        demoMediaInitializer.run();

        assertThat(itemImages()).isEqualTo(imagesBefore);
        assertThat(jdbc.queryForList("SELECT id FROM media_assets ORDER BY id", Long.class))
                .isEqualTo(assetsBefore);
        assertThat(demoFileTimes()).isEqualTo(modifiedBefore);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM media_assets", Long.class)).isEqualTo(7L);
    }

    @Test
    void existingControlledImagesArePreservedButEmptyOrLegacyValuesAreFilled() throws Exception {
        Map<String, Map<String, Object>> byTitle = visibleItems().stream().collect(
                Collectors.toMap(row -> (String) row.get("title"), row -> row));
        Map<String, Object> airpods = byTitle.get("苹果AirPods Pro蓝牙耳机");
        Map<String, Object> mate40 = byTitle.get("华为Mate40手机");
        Map<String, Object> studentCard = byTitle.get("学生证");
        long mate40AssetId = singleImageAssetId((String) mate40.get("images"));
        long studentCardAssetId = singleImageAssetId((String) studentCard.get("images"));

        // 合法受控 ID：即使指向另一演示资产，也不覆盖。
        jdbc.update("UPDATE items SET images = ? WHERE id = ?",
                "[" + mate40AssetId + "]", airpods.get("id"));
        // 旧 URL 文本与空数组：视为无效，应补成该物品自己的演示资产。
        jdbc.update("UPDATE items SET images = ? WHERE id = ?",
                "[\"https://old.example/legacy.jpg\"]", mate40.get("id"));
        jdbc.update("UPDATE items SET images = '[]' WHERE id = ?", studentCard.get("id"));

        demoMediaInitializer.run();

        assertThat(singleImageAssetId((String) jdbc.queryForObject(
                "SELECT images FROM items WHERE id = ?", String.class, airpods.get("id"))))
                .isEqualTo(mate40AssetId);
        assertThat(singleImageAssetId((String) jdbc.queryForObject(
                "SELECT images FROM items WHERE id = ?", String.class, mate40.get("id"))))
                .isEqualTo(mate40AssetId);
        assertThat(singleImageAssetId((String) jdbc.queryForObject(
                "SELECT images FROM items WHERE id = ?", String.class, studentCard.get("id"))))
                .isEqualTo(studentCardAssetId);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM media_assets", Long.class)).isEqualTo(7L);
    }

    private List<Map<String, Object>> visibleItems() {
        return jdbc.queryForList("SELECT id, publisher_id, title, images FROM items "
                + "WHERE status = 'active' ORDER BY id");
    }

    private long singleImageAssetId(String images) throws Exception {
        JsonNode refs = json.readTree(images);
        assertThat(refs.isArray() && refs.size() == 1).as("images must contain one asset").isTrue();
        long assetId = refs.get(0).asLong();
        assertThat(assetId).isPositive();
        return assetId;
    }

    private Map<Long, String> itemImages() {
        Map<Long, String> result = new LinkedHashMap<>();
        jdbc.queryForList("SELECT id, images FROM items WHERE status = 'active' ORDER BY id")
                .forEach(row -> result.put(((Number) row.get("id")).longValue(),
                        (String) row.get("images")));
        return result;
    }

    private Map<Path, java.nio.file.attribute.FileTime> demoFileTimes() throws IOException {
        Map<Path, java.nio.file.attribute.FileTime> result = new LinkedHashMap<>();
        if (!Files.isDirectory(MEDIA_ROOT.resolve("demo"))) {
            return result;
        }
        try (var paths = Files.list(MEDIA_ROOT.resolve("demo"))) {
            for (Path path : paths.sorted().toList()) {
                result.put(path, Files.getLastModifiedTime(path));
            }
        }
        return result;
    }

    private void deleteDemoFiles() {
        Path demo = MEDIA_ROOT.resolve("demo");
        if (!Files.exists(demo)) {
            return;
        }
        try (var paths = Files.walk(demo)) {
            List<Path> all = new ArrayList<>(paths.toList());
            all.sort(Comparator.reverseOrder());
            for (Path path : all) {
                Files.deleteIfExists(path);
            }
        } catch (IOException e) {
            throw new RuntimeException("无法清理测试媒体目录", e);
        }
    }
}

package com.example.lostfound;

import com.example.lostfound.config.DataInitializer;
import com.example.lostfound.config.ProductionConfigValidator;
import com.example.lostfound.config.RuntimeProfileValidator;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.resttestclient.TestRestTemplate;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureTestRestTemplate;
import org.springframework.context.ApplicationContext;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.annotation.DirtiesContext;
import org.testcontainers.mysql.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"ai.enabled=false", "spring.flyway.baseline-on-migrate=false"})
@ActiveProfiles("prod")
@AutoConfigureTestRestTemplate
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@Testcontainers(disabledWithoutDocker = true)
class ProductionStartupIntegrationTest {
    @Container
    static final MySQLContainer MYSQL = new MySQLContainer("mysql:8.0");
    private static final String SIGNING_SECRET = UUID.randomUUID() + UUID.randomUUID().toString();
    private static final String MEDIA_ROOT = Path.of(System.getProperty("java.io.tmpdir"),
            "lostfound-prod-smoke-" + UUID.randomUUID()).toAbsolutePath().toString();

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry properties) {
        properties.add("spring.datasource.url", MYSQL::getJdbcUrl);
        properties.add("spring.datasource.username", MYSQL::getUsername);
        properties.add("spring.datasource.password", MYSQL::getPassword);
        properties.add("jwt.secret", () -> SIGNING_SECRET);
        properties.add("wechat.appid", () -> "test-app-id");
        properties.add("wechat.secret", () -> "test-app-secret");
        properties.add("app.public-api-base-url", () -> "https://api.school.edu/api");
        properties.add("media.upload-dir", () -> MEDIA_ROOT);
    }

    @Autowired TestRestTemplate http;
    @Autowired JdbcTemplate jdbc;
    @Autowired ApplicationContext context;
    @Autowired Environment environment;

    @Test
    void productionStartsOnARealServerWithAllMigrationsAndNoDemoData() {
        assertThat(environment.getActiveProfiles()).containsExactly("prod");
        assertThat(context.getBeansOfType(ProductionConfigValidator.class)).hasSize(1);
        assertThat(context.getBeansOfType(RuntimeProfileValidator.class)).hasSize(1);
        assertThat(context.getBeansOfType(DataInitializer.class)).isEmpty();
        assertThat(context.containsBean("demoMediaInitializer")).isFalse();
        assertThat(Files.notExists(Path.of(MEDIA_ROOT, "demo"))).isTrue();
        assertThat(context.containsBean("corsFilter")).isFalse();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM flyway_schema_history WHERE success = 1",
                Integer.class)).isEqualTo(4);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM users", Integer.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM items", Integer.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM media_assets", Integer.class)).isZero();
        assertThat(http.getForEntity("/api/items/categories", String.class).getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(http.getForEntity("/api/items/my", String.class).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void productionRejectsMockLoginWithoutCreatingAnAccount() {
        var response = http.postForEntity("/api/auth/login", Map.of("code", "mock_openid_demo"), Map.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody()).containsEntry("success", false).doesNotContainKey("token");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM users", Integer.class)).isZero();
    }
}

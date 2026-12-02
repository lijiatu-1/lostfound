package com.example.lostfound;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;
import tools.jackson.databind.json.JsonMapper;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.charset.StandardCharsets;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.sql.DriverManager;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.jar.JarFile;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

/** Runs the packaged Boot launcher, never an IDE/test classpath or local .env. */
@Testcontainers
@Timeout(180)
class PackagedApplicationIT {
    @Container
    static final MySQLContainer MYSQL = new MySQLContainer("mysql:8.0")
            .withPassword(UUID.randomUUID().toString());
    @TempDir Path workingDirectory;
    private static final Pattern PORT = Pattern.compile("Tomcat started on port (\\d+)");
    private static final HttpClient HTTP = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(3)).build();

    @Test
    void packagedJarDefaultsToProductionMigratesAndServesRealHttpWithoutDemoData() throws Exception {
        try (RunningJar app = launch(Map.of())) {
            int port = app.awaitPort();
            assertThat(query("SELECT COUNT(*) FROM flyway_schema_history WHERE success = 1")).isEqualTo(4);
            assertThat(query("SELECT COUNT(*) FROM users")).isZero();
            assertThat(query("SELECT COUNT(*) FROM items")).isZero();
            var items = get(port, "/api/items");
            assertThat(items.statusCode()).isEqualTo(200);
            var itemList = new JsonMapper().readTree(items.body()).path("items");
            assertThat(itemList.isArray()).isTrue();
            assertThat(itemList.size()).isZero();
            assertThat(get(port, "/api/items/my").statusCode()).isEqualTo(401);
            assertThat(get(port, "/api/conversations").statusCode()).isEqualTo(401);
            var mock = HTTP.send(HttpRequest.newBuilder(uri(port, "/api/auth/login"))
                    .timeout(Duration.ofSeconds(5)).header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString("{\"code\":\"mock_openid_demo\"}"))
                    .build(), HttpResponse.BodyHandlers.ofString());
            assertThat(mock.statusCode()).isEqualTo(400);
            assertThat(new JsonMapper().readTree(mock.body()).has("token")).isFalse();
            assertThat(query("SELECT COUNT(*) FROM users")).isZero();
        }
    }

    @Test
    void packagedJarRejectsMissingRequiredSecretInsteadOfFallingBack() throws Exception {
        try (RunningJar app = launch(Map.of("JWT_SECRET", ""))) {
            assertThat(app.process.waitFor(60, TimeUnit.SECONDS)).isTrue();
            assertThat(app.process.exitValue()).isNotZero();
            assertThat(app.logText()).contains("JWT_SECRET")
                    .doesNotContain("HikariPool", "Tomcat started on port", MYSQL.getPassword());
        }
    }

    @Test
    void packagedJarRejectsMixedProfilesBeforeChangingTheDatabase() throws Exception {
        long tables = query("SELECT COUNT(*) FROM information_schema.tables WHERE table_schema = DATABASE()");
        try (RunningJar app = launch(Map.of("SPRING_PROFILES_ACTIVE", "prod,dev"))) {
            assertThat(app.process.waitFor(60, TimeUnit.SECONDS)).isTrue();
            assertThat(app.process.exitValue()).isNotZero();
            assertThat(app.logText()).contains("RuntimeProfileValidator.postProcessBeanFactory")
                    .doesNotContain("Tomcat started on port");
            assertThat(query("SELECT COUNT(*) FROM information_schema.tables WHERE table_schema = DATABASE()"))
                    .isEqualTo(tables);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"DB_URL", "DB_USERNAME", "DB_PASSWORD"})
    void packagedJarRejectsMissingOrBlankDatabaseSettingsBeforePersistence(String variable) throws Exception {
        long tables = query("SELECT COUNT(*) FROM information_schema.tables WHERE table_schema = DATABASE()");
        for (String value : new String[]{"", " \t "}) {
            try (RunningJar app = launch(Map.of(variable, value))) {
                assertThat(app.process.waitFor(30, TimeUnit.SECONDS)).isTrue();
                assertThat(app.process.exitValue()).isNotZero();
                assertThat(app.logText()).contains(variable)
                        .doesNotContain("HikariPool", "Tomcat started on port", MYSQL.getPassword());
                assertThat(query("SELECT COUNT(*) FROM information_schema.tables WHERE table_schema = DATABASE()"))
                        .isEqualTo(tables);
            }
        }
    }

    private RunningJar launch(Map<String, String> overrides) throws Exception {
        String configuredJar = System.getProperty("lostfound.packaged-jar");
        assertThat(configuredJar).as("Run mvn verify so packaging precedes this test").isNotBlank();
        Path jar = Path.of(configuredJar).toAbsolutePath();
        assertThat(jar).isRegularFile();
        try (JarFile archive = new JarFile(jar.toFile())) {
            assertThat(archive.getManifest().getMainAttributes().getValue("Main-Class"))
                    .isEqualTo("org.springframework.boot.loader.launch.JarLauncher");
        }
        boolean windows = System.getProperty("os.name").startsWith("Windows");
        Path java = Path.of(System.getProperty("java.home"), "bin", windows ? "java.exe" : "java");
        Path log = workingDirectory.resolve("boot-" + UUID.randomUUID() + ".log");
        ProcessBuilder builder = new ProcessBuilder(java.toString(), "-Dfile.encoding=UTF-8", "-jar", jar.toString(),
                "--server.address=127.0.0.1", "--server.port=0");
        builder.directory(workingDirectory.toFile()).redirectErrorStream(true).redirectOutput(log.toFile());
        // Deliberately do not inherit real project credentials or Spring flags.
        Map<String, String> environment = builder.environment();
        environment.clear();
        for (String name : List.of("SystemRoot", "WINDIR", "TEMP", "TMP")) {
            String value = System.getenv(name);
            if (value != null) environment.put(name, value);
        }
        Map<String, String> testConfiguration = new HashMap<>();
        testConfiguration.put("DB_URL", MYSQL.getJdbcUrl());
        testConfiguration.put("DB_USERNAME", MYSQL.getUsername());
        testConfiguration.put("DB_PASSWORD", MYSQL.getPassword());
        testConfiguration.put("JWT_SECRET", UUID.randomUUID() + UUID.randomUUID().toString());
        testConfiguration.put("WECHAT_APPID", "test-app-id");
        testConfiguration.put("WECHAT_SECRET", "test-app-secret");
        testConfiguration.put("PUBLIC_API_BASE_URL", "https://api.school.edu/api");
        testConfiguration.put("MEDIA_UPLOAD_DIR", workingDirectory.resolve("media").toString());
        testConfiguration.put("AI_ENABLED", "false");
        testConfiguration.put("FLYWAY_BASELINE_ON_MIGRATE", "false");
        testConfiguration.putAll(overrides);
        testConfiguration.forEach((name, value) -> { if (!value.isEmpty()) environment.put(name, value); });
        return new RunningJar(builder.start(), log);
    }

    private static URI uri(int port, String path) {
        return URI.create("http://127.0.0.1:" + port + path);
    }

    private static HttpResponse<String> get(int port, String path) throws Exception {
        return HTTP.send(HttpRequest.newBuilder(uri(port, path)).timeout(Duration.ofSeconds(5)).GET().build(),
                HttpResponse.BodyHandlers.ofString());
    }

    private static long query(String sql) throws Exception {
        try (var connection = DriverManager.getConnection(MYSQL.getJdbcUrl(), MYSQL.getUsername(), MYSQL.getPassword());
             var statement = connection.createStatement(); var rows = statement.executeQuery(sql)) {
            assertThat(rows.next()).isTrue();
            return rows.getLong(1);
        }
    }

    private record RunningJar(Process process, Path log) implements AutoCloseable {
        String logText() throws Exception {
            // A live file can end mid-character; startup markers are ASCII.
            return new String(Files.readAllBytes(log), StandardCharsets.UTF_8);
        }

        int awaitPort() throws Exception {
            long deadline = System.nanoTime() + Duration.ofSeconds(60).toNanos();
            while (process.isAlive() && System.nanoTime() < deadline) {
                var match = PORT.matcher(logText());
                if (match.find()) return Integer.parseInt(match.group(1));
                Thread.sleep(100);
            }
            throw new AssertionError("Packaged application did not start; inspect temporary test log: " + log);
        }

        @Override public void close() throws Exception {
            process.destroy();
            if (!process.waitFor(5, TimeUnit.SECONDS)) {
                process.destroyForcibly();
                assertThat(process.waitFor(5, TimeUnit.SECONDS)).isTrue();
            }
        }
    }
}

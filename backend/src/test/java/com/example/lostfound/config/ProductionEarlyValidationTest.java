package com.example.lostfound.config;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.env.MapPropertySource;
import org.springframework.test.util.ReflectionTestUtils;

import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

class ProductionEarlyValidationTest {
    private static final Map<String, String> REQUIRED = Map.of(
            "spring.datasource.url", "DB_URL", "spring.datasource.username", "DB_USERNAME",
            "spring.datasource.password", "DB_PASSWORD", "jwt.secret", "JWT_SECRET",
            "wechat.appid", "WECHAT_APPID", "wechat.secret", "WECHAT_SECRET",
            "app.public-api-base-url", "PUBLIC_API_BASE_URL", "media.upload-dir", "MEDIA_UPLOAD_DIR");

    @ParameterizedTest
    @ValueSource(strings = {"spring.datasource.url", "spring.datasource.username", "spring.datasource.password",
            "jwt.secret", "wechat.appid", "wechat.secret", "app.public-api-base-url", "media.upload-dir"})
    void missingRequiredValueFailsBeforeAnyApplicationBeanIsCreated(String property) {
        Map<String, String> configuration = validConfiguration();
        configuration.remove(property);
        assertRejectedBeforeInitialization(configuration, REQUIRED.get(property));
    }

    @ParameterizedTest
    @ValueSource(strings = {"spring.datasource.url", "spring.datasource.username", "spring.datasource.password",
            "jwt.secret", "wechat.appid", "wechat.secret", "app.public-api-base-url", "media.upload-dir"})
    void blankAndUnresolvedRequiredValuesFailBeforeInitialization(String property) {
        for (String invalid : new String[]{"", " \t ", "${MISSING_REQUIRED_TEST_VALUE}"}) {
            Map<String, String> configuration = validConfiguration();
            configuration.put(property, invalid);
            assertRejectedBeforeInitialization(configuration, REQUIRED.get(property));
        }
    }

    @Test
    void completeProductionConfigurationAllowsApplicationInitializationWithoutTrimmingCredentials() {
        AtomicInteger initialized = new AtomicInteger();
        runner(validConfiguration(), initialized).run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(initialized).hasValue(1);
            assertThat(ReflectionTestUtils.getField(context.getBean(ProductionConfigValidator.class), "databasePassword"))
                    .isEqualTo(" private-test-password ");
        });
    }

    @Test
    void enabledAiRequiresItsKeyBeforeApplicationInitialization() {
        for (String key : new String[]{null, "", " \t ", "${MISSING_REQUIRED_TEST_VALUE}"}) {
            Map<String, String> configuration = validConfiguration();
            configuration.put("ai.enabled", "true");
            if (key != null) configuration.put("qwen.api-key", key);
            assertRejectedBeforeInitialization(configuration, "DASHSCOPE_API_KEY");
        }
    }

    @Test
    void enabledAiAllowsAConfiguredKeyWithoutRewritingIt() {
        Map<String, String> configuration = validConfiguration();
        configuration.put("ai.enabled", "true");
        configuration.put("qwen.api-key", " private-test-provider-key ");
        AtomicInteger initialized = new AtomicInteger();
        runner(configuration, initialized).run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(initialized).hasValue(1);
            assertThat(ReflectionTestUtils.getField(context.getBean(ProductionConfigValidator.class), "qwenApiKey"))
                    .isEqualTo(" private-test-provider-key ");
        });
    }

    @Test
    void unsafeQwenBaseUrlFailsBeforeApplicationInitialization() {
        for (String baseUrl : new String[]{
                "http://dashscope.aliyuncs.com/compatible-mode/v1",
                "https://evil.example/compatible-mode/v1",
                "https://dashscope.aliyuncs.com/api/v1",
                "https://dashscope.aliyuncs.com/compatible-mode/v1?proxy=1",
                "https://dashscope.aliyuncs.com:8443/compatible-mode/v1"}) {
            Map<String, String> configuration = validConfiguration();
            configuration.put("qwen.base-url", baseUrl);
            assertRejectedBeforeInitialization(configuration, "qwen.base-url");
        }
    }

    @Test
    void malformedAiEnabledFlagFailsWithoutPrintingItsValue() {
        for (String flag : new String[]{"not-a-boolean", " \t ", "${MISSING_REQUIRED_TEST_VALUE}"}) {
            Map<String, String> configuration = validConfiguration();
            configuration.put("ai.enabled", flag);
            assertRejectedBeforeInitialization(configuration, "AI_ENABLED");
        }
    }

    @Test
    void profileValidationStillRunsBeforeProductionCredentialValidation() {
        runner(Map.of(), new AtomicInteger())
                .withInitializer(context -> context.getEnvironment().setActiveProfiles("prod", "dev"))
                .run(context -> {
                    assertThat(context).hasFailed();
                    assertThat(context.getStartupFailure()).hasMessage(RuntimeProfileValidator.ERROR);
                });
    }

    private void assertRejectedBeforeInitialization(Map<String, String> configuration, String variable) {
        AtomicInteger initialized = new AtomicInteger();
        runner(configuration, initialized).run(context -> {
            assertThat(context).hasFailed();
            assertThat(context.getStartupFailure().toString()).contains(variable)
                    .doesNotContain("private-test-password", "private-test-wechat-secret",
                            "MISSING_REQUIRED_TEST_VALUE");
            String jwt = configuration.get("jwt.secret");
            if (jwt != null && !jwt.isBlank() && !jwt.contains("${")) {
                assertThat(context.getStartupFailure().toString()).doesNotContain(jwt);
            }
            assertThat(initialized).hasValue(0);
        });
    }

    private ApplicationContextRunner runner(Map<String, String> configuration, AtomicInteger initialized) {
        return new ApplicationContextRunner()
                .withInitializer(context -> {
                    var environment = context.getEnvironment();
                    environment.getPropertySources().remove(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME);
                    environment.getPropertySources().remove(StandardEnvironment.SYSTEM_PROPERTIES_PROPERTY_SOURCE_NAME);
                    environment.getPropertySources().addFirst(new MapPropertySource(
                            "testConfiguration", new LinkedHashMap<>(configuration)));
                    environment.setActiveProfiles("prod");
                })
                .withBean("initializationMarker", Object.class, () -> {
                    initialized.incrementAndGet();
                    return new Object();
                })
                .withUserConfiguration(RuntimeProfileValidator.class, ProductionConfigValidator.class);
    }

    private Map<String, String> validConfiguration() {
        Map<String, String> values = new LinkedHashMap<>();
        values.put("spring.datasource.url", "jdbc:mysql://127.0.0.1:3306/test");
        values.put("spring.datasource.username", "test-user");
        values.put("spring.datasource.password", " private-test-password ");
        values.put("jwt.secret", UUID.randomUUID().toString() + UUID.randomUUID());
        values.put("wechat.appid", "test-app-id");
        values.put("wechat.secret", "private-test-wechat-secret");
        values.put("app.public-api-base-url", "https://api.school.edu/api");
        values.put("media.upload-dir", Path.of(System.getProperty("java.io.tmpdir")).toAbsolutePath().toString());
        values.put("ai.enabled", "false");
        return values;
    }
}

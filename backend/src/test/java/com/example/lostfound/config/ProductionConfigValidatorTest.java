package com.example.lostfound.config;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.util.ReflectionTestUtils;

import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ProductionConfigValidatorTest {

    @Test
    void acceptsCompleteProductionConfiguration() {
        ProductionConfigValidator validator = validConfiguration();
        assertThatCode(validator::validate).doesNotThrowAnyException();
    }

    @Test
    void rejectsLocalhostAndWeakJwtSecret() {
        ProductionConfigValidator validator = validConfiguration();
        ReflectionTestUtils.setField(validator, "publicApiBaseUrl", "http://localhost:8080/api");
        assertThatThrownBy(validator::validate).isInstanceOf(IllegalStateException.class);

        ReflectionTestUtils.setField(validator, "publicApiBaseUrl", "https://api.school.edu/api");
        ReflectionTestUtils.setField(validator, "jwtSecret", "change-me");
        assertThatThrownBy(validator::validate).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void rejectsBlankAndWhitespacePaddedShortJwtSecrets() {
        for (String secret : java.util.List.of("", " ".repeat(32), "\t\n".repeat(20), " ".repeat(32) + "short")) {
            ProductionConfigValidator validator = validConfiguration();
            ReflectionTestUtils.setField(validator, "jwtSecret", secret);
            assertThatThrownBy(validator::validate).isInstanceOf(IllegalStateException.class);
        }
    }

    @Test
    void enabledAiRequiresKey() {
        ProductionConfigValidator validator = validConfiguration();
        ReflectionTestUtils.setField(validator, "aiEnabled", true);
        assertThatThrownBy(validator::validate).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("DASHSCOPE_API_KEY");
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "https://dashscope.aliyuncs.com/compatible-mode/v1",
            "https://dashscope.aliyuncs.com/compatible-mode/v1/",
            "https://dashscope-intl.aliyuncs.com/compatible-mode/v1",
            "https://dashscope.aliyuncs.com:443/compatible-mode/v1"})
    void acceptsOfficialDashScopeCompatibleBaseUrls(String baseUrl) {
        ProductionConfigValidator validator = validConfiguration();
        ReflectionTestUtils.setField(validator, "qwenBaseUrl", baseUrl);
        assertThatCode(validator::validate).doesNotThrowAnyException();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "http://dashscope.aliyuncs.com/compatible-mode/v1",
            "https://evil.example/compatible-mode/v1",
            "https://dashscope.aliyuncs.com.evil.example/compatible-mode/v1",
            "https://dashscope.aliyuncs.com/api/v1",
            "https://dashscope.aliyuncs.com/compatible-mode/v1?proxy=1",
            "https://user:pass@dashscope.aliyuncs.com/compatible-mode/v1",
            "https://dashscope.aliyuncs.com:8443/compatible-mode/v1",
            "https://dashscope.aliyuncs.com/compatible-mode/v1#fragment",
            "not-a-url"})
    void rejectsUnsafeDashScopeBaseUrlsEvenWhenAiIsDisabled(String baseUrl) {
        ProductionConfigValidator validator = validConfiguration();
        ReflectionTestUtils.setField(validator, "qwenBaseUrl", baseUrl);
        assertThatThrownBy(validator::validate).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("qwen.base-url");
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "https://127.0.0.2/api", "https://[::1]/api", "https://api.localhost/api",
            "https://user:password@api.school.edu/api", "https://api.school.edu/api?debug=true",
            "https://api.school.edu/api#fragment", "https://api.school.edu/v1/api",
            "https://api.school.edu/api/", "https://api.school.edu:/api",
            "https://api.school.edu:0/api", "https://api.school.edu:65536/api",
            "https://api.school.edu:0000443/api", "https://api.school.edu./api",
            "https://api..school.edu/api", "https://api.school.123/api",
            "https://api.example.edu/api", "https://example.com/api", "https://api.example.org/api",
            "https://api.test/api", "https://api.invalid/api", "not-a-url"
    })
    void rejectsUnsafeOrUnusableProductionOrigins(String baseUrl) {
        ProductionConfigValidator validator = validConfiguration();
        ReflectionTestUtils.setField(validator, "publicApiBaseUrl", baseUrl);
        assertThatThrownBy(validator::validate).isInstanceOf(IllegalStateException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"https://api.school.edu/api", "https://api.school.edu:443/api",
            "https://api.school.edu:8443/api", "https://API.SCHOOL.EDU/api"})
    void acceptsValidHttpsDomainAndOptionalPort(String baseUrl) {
        ProductionConfigValidator validator = validConfiguration();
        ReflectionTestUtils.setField(validator, "publicApiBaseUrl", baseUrl);
        assertThatCode(validator::validate).doesNotThrowAnyException();
    }

    private ProductionConfigValidator validConfiguration() {
        ProductionConfigValidator validator = new ProductionConfigValidator();
        ReflectionTestUtils.setField(validator, "databaseUrl", "jdbc:mysql://127.0.0.1:3306/test");
        ReflectionTestUtils.setField(validator, "databaseUsername", "test-user");
        ReflectionTestUtils.setField(validator, "databasePassword", "test-only-database-password");
        ReflectionTestUtils.setField(validator, "publicApiBaseUrl", "https://api.school.edu/api");
        ReflectionTestUtils.setField(validator, "jwtSecret", "test-only-random-jwt-secret-long-enough");
        ReflectionTestUtils.setField(validator, "wechatAppId", "test-app-id");
        ReflectionTestUtils.setField(validator, "wechatSecret", "test-app-secret");
        ReflectionTestUtils.setField(validator, "uploadDir",
                Path.of(System.getProperty("java.io.tmpdir")).toAbsolutePath().toString());
        ReflectionTestUtils.setField(validator, "aiEnabled", false);
        ReflectionTestUtils.setField(validator, "qwenApiKey", "");
        ReflectionTestUtils.setField(validator, "qwenBaseUrl",
                "https://dashscope.aliyuncs.com/compatible-mode/v1");
        return validator;
    }
}

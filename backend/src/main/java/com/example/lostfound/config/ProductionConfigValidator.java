package com.example.lostfound.config;

import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.context.EnvironmentAware;
import org.springframework.context.annotation.Profile;
import org.springframework.core.Ordered;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;
import com.example.lostfound.util.QwenEndpoint;

import java.net.URI;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;

@Component
@Profile("prod")
public class ProductionConfigValidator implements BeanFactoryPostProcessor, EnvironmentAware, Ordered {
    private Environment environment;
    private String databaseUrl;
    private String databaseUsername;
    private String databasePassword;
    private String publicApiBaseUrl;
    private String jwtSecret;
    private String wechatAppId;
    private String wechatSecret;
    private String uploadDir;
    private boolean aiEnabled;
    private String qwenApiKey;
    private String qwenBaseUrl;

    @Override
    public void setEnvironment(Environment environment) {
        this.environment = environment;
    }

    @Override
    public int getOrder() {
        return Ordered.LOWEST_PRECEDENCE;
    }

    @Override
    public void postProcessBeanFactory(ConfigurableListableBeanFactory beanFactory) {
        // Read only configuration metadata. Do not instantiate a DataSource or any
        // application bean before all required production settings are checked.
        databaseUrl = configured("spring.datasource.url", "DB_URL", true);
        databaseUsername = configured("spring.datasource.username", "DB_USERNAME", true);
        databasePassword = configured("spring.datasource.password", "DB_PASSWORD", true);
        publicApiBaseUrl = configured("app.public-api-base-url", "PUBLIC_API_BASE_URL", true);
        jwtSecret = configured("jwt.secret", "JWT_SECRET", true);
        wechatAppId = configured("wechat.appid", "WECHAT_APPID", true);
        wechatSecret = configured("wechat.secret", "WECHAT_SECRET", true);
        uploadDir = configured("media.upload-dir", "MEDIA_UPLOAD_DIR", true);
        String flag = configured("ai.enabled", "AI_ENABLED", false);
        if (flag != null && !"true".equalsIgnoreCase(flag.strip()) && !"false".equalsIgnoreCase(flag.strip())) {
            throw new IllegalStateException("生产 AI_ENABLED 必须为 true 或 false");
        }
        aiEnabled = flag != null && "true".equalsIgnoreCase(flag.strip());
        qwenApiKey = configured("qwen.api-key", "DASHSCOPE_API_KEY", aiEnabled);
        qwenBaseUrl = configured("qwen.base-url", "QWEN_BASE_URL", false);
        if (qwenBaseUrl == null || qwenBaseUrl.isBlank()) {
            qwenBaseUrl = "https://dashscope.aliyuncs.com/compatible-mode/v1";
        }
        validate();
    }

    private String configured(String property, String variable, boolean required) {
        String value;
        try {
            value = environment.getProperty(property);
        } catch (RuntimeException exception) {
            // Placeholder/conversion errors may contain credentials. Do not chain
            // the original exception or include the supplied value in diagnostics.
            throw new IllegalStateException("生产配置无法读取：" + variable);
        }
        if (required) requireNonBlank(value, variable);
        return value;
    }

    private void requireNonBlank(String value, String variable) {
        if (value == null || value.isBlank()) throw new IllegalStateException("生产必填配置不能为空：" + variable);
    }

    public void validate() {
        requireNonBlank(databaseUrl, "DB_URL");
        requireNonBlank(databaseUsername, "DB_USERNAME");
        requireNonBlank(databasePassword, "DB_PASSWORD");
        validateApiBaseUrl();
        boolean absoluteDirectory;
        try {
            absoluteDirectory = uploadDir != null && Path.of(uploadDir).isAbsolute();
        } catch (IllegalArgumentException exception) {
            absoluteDirectory = false;
        }
        if (!absoluteDirectory) {
            throw new IllegalStateException("生产图片目录必须是持久化私有卷的绝对路径");
        }
        if (jwtSecret == null || jwtSecret.strip().length() < 32
                || jwtSecret.toLowerCase(Locale.ROOT).contains("change")
                || jwtSecret.toLowerCase(Locale.ROOT).contains("example")) {
            throw new IllegalStateException("生产 JWT_SECRET 必须是至少 32 字符的随机值");
        }
        if (wechatAppId == null || wechatAppId.isBlank()
                || wechatSecret == null || wechatSecret.isBlank()) {
            throw new IllegalStateException("生产微信凭据不能为空");
        }
        try {
            QwenEndpoint.normalizedBaseUrl(qwenBaseUrl);
        } catch (IllegalArgumentException invalidQwenBaseUrl) {
            throw new IllegalStateException(
                    "生产 qwen.base-url 必须为 DashScope HTTPS 兼容接口地址");
        }
        if (aiEnabled && (qwenApiKey == null || qwenApiKey.isBlank())) {
            throw new IllegalStateException("启用 AI 识图时必须配置 DASHSCOPE_API_KEY");
        }
    }

    private void validateApiBaseUrl() {
        URI uri;
        try {
            uri = URI.create(publicApiBaseUrl);
        } catch (IllegalArgumentException | NullPointerException exception) {
            throw new IllegalStateException("生产 API 基址格式无效");
        }
        String host = uri.getHost();
        if (!"https".equalsIgnoreCase(uri.getScheme()) || host == null
                || !uri.getRawAuthority().matches("(?i)[a-z0-9.-]+(?::[0-9]{1,5})?")
                || uri.getUserInfo() != null || uri.getRawQuery() != null || uri.getRawFragment() != null
                || !"/api".equals(uri.getRawPath()) || uri.getPort() == 0 || uri.getPort() > 65535) {
            throw new IllegalStateException("生产 API 基址必须为 HTTPS 域名和 /api 路径，不含账号、查询或片段");
        }
        host = host.toLowerCase(Locale.ROOT);
        String[] labels = host.split("\\.", -1);
        if (host.length() > 253 || labels.length < 2
                || !labels[labels.length - 1].matches(".*[a-z].*")
                || java.util.Arrays.stream(labels).anyMatch(label ->
                    !label.matches("[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?"))) {
            throw new IllegalStateException("生产 API 必须使用合法域名，不能使用 IP 或 localhost");
        }
        for (String reserved : List.of("localhost", "example", "test", "invalid",
                "example.edu", "example.com", "example.net", "example.org")) {
            if (host.equals(reserved) || host.endsWith("." + reserved)) {
                throw new IllegalStateException("生产 API 不能使用本地域名或示例域名");
            }
        }
    }
}

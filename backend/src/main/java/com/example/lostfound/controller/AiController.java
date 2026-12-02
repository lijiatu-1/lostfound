package com.example.lostfound.controller;

import com.example.lostfound.entity.MediaAsset;
import com.example.lostfound.service.AiUsageService;
import com.example.lostfound.service.MediaAssetService;
import com.example.lostfound.service.UserService;
import com.example.lostfound.util.RequestId;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClientResponseException;

import java.io.IOException;
import java.net.SocketTimeoutException;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Only a user's own managed item image may be transmitted to the fixed provider endpoint. */
@RestController
@RequestMapping("/api/ai")
public class AiController {
    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(AiController.class);
    private static final String ENDPOINT = "https://open.bigmodel.cn/api/paas/v4/chat/completions";
    private static final java.util.regex.Pattern PHONE_NUMBER =
            java.util.regex.Pattern.compile("(?<![0-9])1[3-9](?:[\\s-]?[0-9]){9}(?![0-9])");
    private static final java.util.regex.Pattern LONG_NUMBER =
            java.util.regex.Pattern.compile("(?<![0-9])(?:[0-9][\\s-]?){5,}[0-9](?![0-9])");
    private static final Set<String> CATEGORIES = Set.of(
            "证件卡片", "电子产品", "服饰配件", "学习用品", "生活用品", "其他物品");
    private static final Set<String> ACCOUNT_LIMIT_CODES = Set.of("1113", "1309", "1311", "1313", "1314", "1315");
    private static final Set<String> PLATFORM_QUOTA_CODES = Set.of("1308", "1310", "1316", "1317", "1318", "1319", "1320", "1321");
    private static final String PROMPT = "你是校园失物招领助手。只描述图片中可见的物品，不推断个人身份，"
            + "不要抄录姓名、学号、电话、证件号码或二维码内容。"
            + "只返回 JSON，字段为 title（10字内名称）、description（50字内可见特征）、"
            + "category（证件卡片/电子产品/服饰配件/学习用品/生活用品/其他物品之一）。";

    private final MediaAssetService assets;
    private final AiUsageService usage;
    private final UserService users;
    private final JsonMapper mapper;
    private final RestTemplate restTemplate;
    private final String apiKey;
    private final String model;
    private final boolean enabled;
    private final long maxBytes;
    private final long maxPixels;

    public AiController(MediaAssetService assets, AiUsageService usage, UserService users,
                        JsonMapper mapper,
                        @Value("${zhipu.api-key:}") String apiKey,
                        @Value("${zhipu.model:glm-4.6v-flash}") String model,
                        @Value("${ai.enabled:false}") boolean enabled,
                        @Value("${media.max-upload-bytes:5242880}") long maxBytes,
                        @Value("${media.max-pixels:16000000}") long maxPixels) {
        this.assets = assets;
        this.usage = usage;
        this.users = users;
        this.mapper = mapper;
        this.apiKey = apiKey;
        if (model == null || !model.matches("[A-Za-z0-9][A-Za-z0-9._-]{0,79}")) {
            throw new IllegalArgumentException("AI 模型配置无效，请填写模型标识而非 URL");
        }
        this.model = model;
        this.enabled = enabled;
        this.maxBytes = maxBytes;
        this.maxPixels = maxPixels;
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(5000);
        factory.setReadTimeout(20000);
        this.restTemplate = new RestTemplate(factory);
    }

    @PostMapping("/recognize")
    public ResponseEntity<?> recognize(@RequestAttribute("userId") Long userId,
                                       @RequestBody Map<String, Object> body) {
        if (body.size() != 1 || !(body.get("assetId") instanceof Number || body.get("assetId") instanceof String)) {
            throw new IllegalArgumentException("仅接受 assetId");
        }
        Long assetId = RequestId.fromNumberOrString(body.get("assetId"), "assetId");
        if (!users.isAuthenticated(userId)) throw new SecurityException("请先完成校园卡认证");
        MediaAsset asset = assets.requireOwnedAsset(userId, assetId, MediaAssetService.PURPOSE_ITEM);
        if (asset.getSizeBytes() == null || asset.getSizeBytes() <= 0 || asset.getSizeBytes() > maxBytes
                || asset.getWidth() == null || asset.getHeight() == null
                || asset.getWidth() <= 0 || asset.getHeight() <= 0
                || (long) asset.getWidth() * asset.getHeight() > maxPixels) {
            throw new IllegalArgumentException("图片超出识别限制");
        }
        if (!enabled || apiKey == null || apiKey.isBlank()) {
            return failure(HttpStatus.SERVICE_UNAVAILABLE, "AI 识图暂未配置，请手动填写");
        }

        byte[] image;
        try {
            image = assets.readContent(asset);
        } catch (IOException e) {
            return failure(HttpStatus.NOT_FOUND, "图片暂时无法读取，请重新上传");
        }
        if (image.length == 0 || image.length > maxBytes) {
            throw new IllegalArgumentException("图片超出识别限制");
        }
        if (!usage.tryConsume(userId)) {
            return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS).body(Map.of(
                    "success", false, "code", "AI_DAILY_LIMIT_REACHED", "message", "今日 AI 识图次数已用完，请明天再试"));
        }

        ResponseEntity<String> response;
        try {
            HttpHeaders headers = new HttpHeaders();
            headers.setContentType(MediaType.APPLICATION_JSON);
            headers.setBearerAuth(apiKey);
            String dataUrl = "data:" + asset.getContentType() + ";base64,"
                    + Base64.getEncoder().encodeToString(image);
            Map<String, Object> text = Map.of("type", "text", "text", PROMPT);
            Map<String, Object> picture = Map.of("type", "image_url", "image_url", Map.of("url", dataUrl));
            Map<String, Object> request = Map.of(
                    "model", model,
                    "messages", List.of(Map.of("role", "user", "content", List.of(text, picture))));
            response = restTemplate.postForEntity(
                    ENDPOINT, new HttpEntity<>(request, headers), String.class);
        } catch (ResourceAccessException e) {
            if (e.getMostSpecificCause() instanceof SocketTimeoutException) {
                return providerFailure("AI_PROVIDER_TIMEOUT", "智谱识图请求超时，请稍后手动重试或手动填写");
            }
            return providerFailure("AI_PROVIDER_UNAVAILABLE", "与智谱识图服务通信失败，请稍后手动重试或手动填写");
        } catch (RestClientResponseException e) {
            String providerCode = e.getStatusCode().value() == 429 ? safeProviderLimitCode(e) : "unknown";
            // Only canonical allowlisted codes may reach diagnostics, never the original
            // exception, response text/headers, request or image data.
            log.warn("AI provider request failed: httpStatus={}, providerCode={}", e.getStatusCode().value(), providerCode);
            if (e.getStatusCode().value() == 429) return providerLimitFailure(providerCode);
            if (e.getStatusCode().is5xxServerError()) {
                return providerFailure("AI_PROVIDER_BUSY", "智谱识图服务暂时不可用或繁忙，请稍后手动重试或手动填写");
            }
            // Provider 401/403/429 must not expire the user's JWT or masquerade as our daily quota.
            return providerFailure("AI_PROVIDER_REJECTED", "智谱拒绝了识图请求，请联系管理员检查模型或服务权限，或手动填写");
        } catch (Exception e) {
            // Do not log or return provider payloads: they may contain image data or credentials.
            return providerFailure("AI_RECOGNITION_FAILED", "AI 识图失败，请稍后重试或手动填写");
        }

        try {
            return ResponseEntity.ok(parseResult(response.getBody()));
        } catch (Exception e) {
            return providerFailure("AI_RESULT_INVALID", "识图结果格式异常，请手动重试或手动填写");
        }
    }

    private String safeProviderLimitCode(RestClientResponseException error) {
        byte[] body = error.getResponseBodyAsByteArray();
        // Bound diagnostic parsing; this does not impose a transport-response size limit.
        if (body == null || body.length == 0 || body.length > 4096) return "unknown";
        try {
            JsonNode code = mapper.readTree(body).path("error").path("code");
            String value = code.isString() ? code.asString()
                    : code.isIntegralNumber() && code.canConvertToInt() ? Integer.toString(code.asInt()) : "";
            if ("1302".equals(value) || "1305".equals(value)
                    || ACCOUNT_LIMIT_CODES.contains(value) || PLATFORM_QUOTA_CODES.contains(value)) return value;
        } catch (Exception ignored) {
            // Malformed or unexpected provider content is not diagnostic output.
        }
        return "unknown";
    }

    private ResponseEntity<Map<String, Object>> providerLimitFailure(String code) {
        if ("1302".equals(code)) return providerFailure("AI_PROVIDER_RATE_LIMITED",
                "智谱账号当前请求频率受限，请稍后手动重试或手动填写。");
        if ("1305".equals(code)) return providerFailure("AI_PROVIDER_BUSY",
                "智谱模型当前访问量较大，请稍后手动重试或手动填写。");
        if (PLATFORM_QUOTA_CODES.contains(code)) return providerFailure("AI_PROVIDER_QUOTA_EXCEEDED",
                "智谱平台使用限额暂不可用，请管理员核查额度；可继续手动填写。");
        if (ACCOUNT_LIMIT_CODES.contains(code)) return providerFailure("AI_PROVIDER_ACCOUNT_UNAVAILABLE",
                "智谱账号状态或模型权限暂不可用，请管理员核查平台设置；可继续手动填写。");
        return providerFailure("AI_PROVIDER_RESTRICTED",
                "智谱当前限制了识图请求，请管理员核查平台状态；可继续手动填写。");
    }

    private Map<String, Object> parseResult(String response) throws IOException {
        JsonNode choices = mapper.readTree(response).path("choices");
        if (!choices.isArray() || choices.isEmpty()) throw new IOException("没有识图结果");
        String content = choices.get(0).path("message").path("content").asString("");
        int start = content.indexOf('{');
        int end = content.lastIndexOf('}');
        if (start < 0 || end <= start) throw new IOException("识图结果格式错误");
        JsonNode result = mapper.readTree(content.substring(start, end + 1));
        String title = clipped(result.path("title").asString(""), 10);
        String description = clipped(result.path("description").asString(""), 50);
        String category = result.path("category").asString("");
        if (title.isBlank() || description.isBlank()) throw new IOException("识图结果为空");
        return Map.of("success", true, "title", title, "description", description,
                "category", CATEGORIES.contains(category) ? category : "其他物品");
    }

    private String clipped(String value, int maxLength) {
        String clean = value.replaceAll("[\\p{Cntrl}]", " ")
                .replaceAll(PHONE_NUMBER.pattern(), "[号码已隐藏]")
                .replaceAll(LONG_NUMBER.pattern(), "[号码已隐藏]").trim();
        return clean.length() > maxLength ? clean.substring(0, maxLength) : clean;
    }

    private ResponseEntity<Map<String, Object>> failure(HttpStatus status, String message) {
        return ResponseEntity.status(status).body(Map.of("success", false, "message", message));
    }

    private ResponseEntity<Map<String, Object>> providerFailure(String code, String message) {
        return ResponseEntity.status(HttpStatus.BAD_GATEWAY)
                .body(Map.of("success", false, "code", code, "message", message));
    }
}

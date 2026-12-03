package com.example.lostfound.controller;

import com.example.lostfound.entity.MediaAsset;
import com.example.lostfound.service.AiUsageService;
import com.example.lostfound.service.MediaAssetService;
import com.example.lostfound.service.UserService;
import com.example.lostfound.util.QwenEndpoint;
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
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Only a user's own managed item image may be transmitted to the fixed provider endpoint. */
@RestController
@RequestMapping("/api/ai")
public class AiController {
    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(AiController.class);
    private static final java.util.regex.Pattern PHONE_NUMBER =
            java.util.regex.Pattern.compile("(?<![0-9])1[3-9](?:[\\s-]?[0-9]){9}(?![0-9])");
    private static final java.util.regex.Pattern LONG_NUMBER =
            java.util.regex.Pattern.compile("(?<![0-9])(?:[0-9][\\s-]?){5,}[0-9](?![0-9])");
    private static final Set<String> CATEGORIES = Set.of(
            "证件卡片", "电子产品", "服饰配件", "学习用品", "生活用品", "其他物品");
    private static final int MAX_OUTPUT_TOKENS = 1024;
    private static final String PROMPT = "你是校园失物招领助手。只描述图片中可见的物品，不推断个人身份，"
            + "不要抄录姓名、学号、电话、证件号码或二维码内容。"
            + "只返回一个 JSON 对象，不要 markdown 代码块、不要解释、不要思考过程，"
            + "字段仅 title（10字内名称）、description（50字内可见特征）、"
            + "category（证件卡片/电子产品/服饰配件/学习用品/生活用品/其他物品之一）。";

    private final MediaAssetService assets;
    private final AiUsageService usage;
    private final UserService users;
    private final JsonMapper mapper;
    private final RestTemplate restTemplate;
    private final String apiKey;
    private final String model;
    private final String endpoint;
    private final boolean enabled;
    private final long maxBytes;
    private final long maxPixels;

    public AiController(MediaAssetService assets, AiUsageService usage, UserService users,
                        JsonMapper mapper,
                        @Value("${qwen.api-key:}") String apiKey,
                        @Value("${qwen.model:qwen3.7-flash}") String model,
                        @Value("${qwen.base-url:https://dashscope.aliyuncs.com/compatible-mode/v1}") String baseUrl,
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
        this.endpoint = QwenEndpoint.completionsEndpoint(baseUrl);
        this.enabled = enabled;
        this.maxBytes = maxBytes;
        this.maxPixels = maxPixels;
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(5000);
        factory.setReadTimeout(30000);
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
                    "messages", List.of(Map.of("role", "user", "content", List.of(text, picture))),
                    "enable_thinking", false,
                    "max_tokens", MAX_OUTPUT_TOKENS);
            response = restTemplate.postForEntity(
                    endpoint, new HttpEntity<>(request, headers), String.class);
        } catch (ResourceAccessException e) {
            if (e.getMostSpecificCause() instanceof SocketTimeoutException) {
                return providerFailure("AI_PROVIDER_TIMEOUT", "识图请求超时，请稍后手动重试或手动填写");
            }
            return providerFailure("AI_PROVIDER_UNAVAILABLE", "与识图服务通信失败，请稍后手动重试或手动填写");
        } catch (RestClientResponseException e) {
            int status = e.getStatusCode().value();
            String providerCode = safeProviderCode(e);
            // Only a normalized allowlisted code or "unknown" may reach diagnostics,
            // never the original exception, response text/headers, request or image.
            log.warn("AI provider request failed: httpStatus={}, providerCode={}",
                    status, diagnosticProviderCode(providerCode));
            return providerResponseFailure(status, providerCode);
        } catch (Exception e) {
            // Do not log or return provider payloads: they may contain image data or credentials.
            return providerFailure("AI_RECOGNITION_FAILED", "识图失败，请稍后重试或手动填写");
        }

        try {
            return ResponseEntity.ok(parseResult(response.getBody()));
        } catch (ResultException e) {
            logParseFailure(e);
            return providerFailure(e.code, e.userMessage);
        } catch (Exception e) {
            log.warn("AI result parse failed: code=unknown, contentKind=unknown, contentLength=0, "
                    + "finishReason=unknown, reasoningLength=0, hasBrace=false");
            return providerFailure("AI_RESULT_INVALID", "识图结果格式异常，请手动重试或手动填写");
        }
    }

    private void logParseFailure(ResultException error) {
        ResultDiagnostic diagnostic = error.diagnostic;
        // Only bounded, non-content metadata is logged. Never log the response, image or Key.
        log.warn("AI result parse failed: code={}, contentKind={}, contentLength={}, "
                        + "finishReason={}, reasoningLength={}, hasBrace={}",
                error.code, diagnostic.contentKind, diagnostic.contentLength,
                diagnostic.finishReason, diagnostic.reasoningLength, diagnostic.hasBrace);
    }

    private String safeProviderCode(RestClientResponseException error) {
        byte[] body = error.getResponseBodyAsByteArray();
        // Bound diagnostic parsing; this does not impose a transport-response size limit.
        if (body == null || body.length == 0 || body.length > 4096) return "unknown";
        try {
            JsonNode code = mapper.readTree(body).path("error").path("code");
            if (!code.isString()) return "unknown";
            String normalized = code.asString().strip().toLowerCase(Locale.ROOT);
            return normalized.matches("[a-z0-9._-]{1,80}") ? normalized : "unknown";
        } catch (Exception ignored) {
            // Malformed or unexpected provider content is not diagnostic output.
            return "unknown";
        }
    }

    private String diagnosticProviderCode(String code) {
        return containsAny(code, "ratequota", "limitrequests", "limit_requests", "ratelimit",
                "rate_limit", "resourceexhausted", "toomanyrequests", "allocationquota",
                "insufficient_quota", "insufficientquota", "account_arrears", "accountarrears",
                "quota", "access_denied", "accessdenied", "permission", "notauthorized",
                "not_authorized", "forbidden", "throttling", "data_inspection", "datainspection",
                "invalid_api_key", "invalidapikey", "model_not_found", "modelnotfound",
                "invalid_parameter", "invalidparameter", "internalerror", "internal_error",
                "serviceunavailable", "arrearage")
                ? code : "unknown";
    }

    private ResponseEntity<Map<String, Object>> providerResponseFailure(int status, String code) {
        if (status >= 500) {
            return providerFailure("AI_PROVIDER_BUSY", "识图服务暂时不可用或繁忙，请稍后手动重试或手动填写");
        }
        if (status == 429) {
            // Specific DashScope codes first: AllocationQuota is a quota limit even
            // though it also contains the generic "throttling" prefix.
            if (containsAny(code, "ratequota", "limitrequests", "limit_requests",
                    "ratelimit", "rate_limit", "resourceexhausted", "toomanyrequests")) {
                return providerFailure("AI_PROVIDER_RATE_LIMITED",
                        "识图服务当前请求频率受限，请稍后手动重试或手动填写。");
            }
            if (containsAny(code, "allocationquota", "insufficient_quota", "insufficientquota",
                    "account_arrears", "accountarrears")) {
                return providerFailure("AI_PROVIDER_QUOTA_EXCEEDED",
                        "识图服务的平台额度或账户配额暂不可用，请管理员核查；可继续手动填写。");
            }
            if (containsAny(code, "quota")) {
                return providerFailure("AI_PROVIDER_QUOTA_EXCEEDED",
                        "识图服务的平台额度或账户配额暂不可用，请管理员核查；可继续手动填写。");
            }
            if (containsAny(code, "access_denied", "accessdenied", "permission",
                    "notauthorized", "not_authorized", "forbidden")) {
                return providerFailure("AI_PROVIDER_ACCOUNT_UNAVAILABLE",
                        "识图服务的账号状态或模型权限暂不可用，请管理员核查平台设置；可继续手动填写。");
            }
            if (containsAny(code, "throttling")) {
                return providerFailure("AI_PROVIDER_RATE_LIMITED",
                        "识图服务当前请求频率受限，请稍后手动重试或手动填写。");
            }
            return providerFailure("AI_PROVIDER_RESTRICTED",
                    "识图服务当前限制了请求，请管理员核查平台状态；可继续手动填写。");
        }
        if (status == 400 && containsAny(code, "data_inspection", "datainspection")) {
            return providerFailure("AI_RECOGNITION_FAILED",
                    "图片未通过内容审核，请更换图片或手动填写。");
        }
        if (status == 400 || status == 401 || status == 403 || status == 404) {
            return providerFailure("AI_PROVIDER_REJECTED",
                    "识图服务拒绝了请求，请管理员检查 API Key、模型权限或参数，或手动填写");
        }
        return providerFailure("AI_PROVIDER_REJECTED",
                "识图服务拒绝了请求，请管理员检查 API Key、模型权限或参数，或手动填写");
    }

    private boolean containsAny(String value, String... needles) {
        for (String needle : needles) {
            if (value.contains(needle)) return true;
        }
        return false;
    }

    private Map<String, Object> parseResult(String response) throws ResultException {
        JsonNode root;
        try {
            root = mapper.readTree(response);
        } catch (Exception e) {
            throw invalidResult(new ResultDiagnostic("unknown", 0, "unknown", 0, false));
        }
        JsonNode choices = root.path("choices");
        if (!choices.isArray() || choices.isEmpty()) {
            throw invalidResult(new ResultDiagnostic("missing", 0, "unknown", 0, false));
        }
        JsonNode choice = choices.get(0);
        JsonNode message = choice.path("message");
        JsonNode contentNode = message.path("content");
        String content = contentText(contentNode);
        String finishReason = safeFinishReason(choice.path("finish_reason").asString(""));
        int reasoningLength = contentText(message.path("reasoning_content")).length();
        ResultDiagnostic diagnostic = new ResultDiagnostic(
                contentKind(contentNode), content.length(), finishReason, reasoningLength,
                content.contains("{") && content.contains("}"));
        if ("length".equals(finishReason)) {
            throw new ResultException("AI_RESULT_INCOMPLETE",
                    "识图结果不完整，请手动重试或手动填写", diagnostic);
        }
        if (content.isBlank()) {
            throw new ResultException("AI_RESULT_INCOMPLETE",
                    "识图结果不完整，请手动重试或手动填写", diagnostic);
        }
        String cleaned = stripMarkdownFence(content);
        int start = cleaned.indexOf('{');
        int end = cleaned.lastIndexOf('}');
        if (start < 0 || end <= start) throw invalidResult(diagnostic);
        JsonNode result;
        try {
            result = mapper.readTree(cleaned.substring(start, end + 1));
        } catch (Exception e) {
            throw invalidResult(diagnostic);
        }
        String title = clipped(result.path("title").asString(""), 10);
        String description = clipped(result.path("description").asString(""), 50);
        String category = result.path("category").asString("");
        if (title.isBlank() || description.isBlank()) throw invalidResult(diagnostic);
        return Map.of("success", true, "title", title, "description", description,
                "category", CATEGORIES.contains(category) ? category : "其他物品");
    }

    private String contentText(JsonNode content) {
        if (content.isString()) return content.asString("");
        if (content.isObject()) return content.path("text").asString("");
        if (content.isArray()) {
            StringBuilder text = new StringBuilder();
            for (JsonNode part : content) {
                if (part.isString()) text.append(part.asString(""));
                else if (part.isObject()) text.append(part.path("text").asString(""));
            }
            return text.toString();
        }
        return "";
    }

    private String contentKind(JsonNode content) {
        if (content.isString()) return "string";
        if (content.isArray()) return "array";
        if (content.isNull()) return "null";
        if (content.isMissingNode()) return "missing";
        return "other";
    }

    private String safeFinishReason(String value) {
        if (value == null || value.isBlank()) return "unknown";
        String normalized = value.strip().toLowerCase(Locale.ROOT);
        return switch (normalized) {
            case "stop", "length", "content_filter", "tool_calls", "function_call" -> normalized;
            default -> "other";
        };
    }

    private String stripMarkdownFence(String value) {
        String text = value.strip();
        if (!text.startsWith("```")) return text;
        int firstLine = text.indexOf('\n');
        text = firstLine >= 0 ? text.substring(firstLine + 1) : text.substring(3);
        int closingFence = text.lastIndexOf("```");
        if (closingFence >= 0) text = text.substring(0, closingFence);
        return text.strip();
    }

    private ResultException invalidResult(ResultDiagnostic diagnostic) {
        return new ResultException("AI_RESULT_INVALID",
                "识图结果格式异常，请手动重试或手动填写", diagnostic);
    }

    private record ResultDiagnostic(String contentKind, int contentLength, String finishReason,
                                    int reasoningLength, boolean hasBrace) { }

    private static final class ResultException extends IOException {
        private final String code;
        private final String userMessage;
        private final ResultDiagnostic diagnostic;

        private ResultException(String code, String userMessage, ResultDiagnostic diagnostic) {
            super(userMessage);
            this.code = code;
            this.userMessage = userMessage;
            this.diagnostic = diagnostic;
        }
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

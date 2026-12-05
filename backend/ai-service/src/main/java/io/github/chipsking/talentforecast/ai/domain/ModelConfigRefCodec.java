package io.github.chipsking.talentforecast.ai.domain;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.http.HttpStatus;

import java.net.URI;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

public final class ModelConfigRefCodec {

    private static final Set<String> ALLOWED_JSON_KEYS = Set.of("endpoint", "baseUrl", "model", "readTimeoutMs");
    private static final Pattern SECRET_KEY_PATTERN = Pattern.compile(
            "(?i).*(?:api[_-]?key|secret|token|password|passwd|auth|credential|header).*"
    );
    private static final Pattern PLAINTEXT_SECRET_PATTERN = Pattern.compile(
            "(?i)(?:sk-[a-z0-9]{6,}|\"api[_-]?key\"\\s*:|bearer\\s+[a-z0-9._-]{8,}|secret\\s*=|ghp_[a-z0-9]{10,}|aiza[0-9a-z_-]{15,})"
    );
    private static final Pattern SAFE_BUILTIN_PATTERN = Pattern.compile(
            "^builtin://[a-zA-Z0-9][a-zA-Z0-9._/-]{0,127}$"
    );

    private ModelConfigRefCodec() {
    }

    public static ValidatedConfig validateAndNormalize(ObjectMapper objectMapper,
                                                       String rawConfigRef,
                                                       String capabilityCode) {
        if (rawConfigRef == null || rawConfigRef.isBlank()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_CONFIG_REF", "模型配置引用 configRef 不能为空");
        }
        String trimmed = rawConfigRef.trim();

        if (trimmed.startsWith("builtin://")) {
            if (capabilityCode != null && !"DEMAND_FORECAST".equalsIgnoreCase(capabilityCode.trim())) {
                throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "INVALID_MODEL_CONFIG",
                        "仅 DEMAND_FORECAST 能力允许使用 builtin:// 内置模型配置");
            }
            if (trimmed.contains("..") || !SAFE_BUILTIN_PATTERN.matcher(trimmed).matches()) {
                throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "INVALID_MODEL_CONFIG",
                        "builtin:// 引用格式不合法");
            }
            return new ValidatedConfig(trimmed, new ParsedConfigRef(null, null, null, trimmed));
        }

        if (isHttpUrlPrefix(trimmed)) {
            String cleanUrl = validateEndpointUrl(trimmed);
            Map<String, Object> canonicalMap = new LinkedHashMap<>();
            canonicalMap.put("endpoint", cleanUrl);
            String canonical = serializeJson(objectMapper, canonicalMap);
            return new ValidatedConfig(canonical, new ParsedConfigRef(cleanUrl, null, null, null));
        }

        if (trimmed.startsWith("{")) {
            JsonNode node;
            try {
                node = objectMapper.readTree(trimmed);
            } catch (Exception ex) {
                throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "INVALID_MODEL_CONFIG", "模型配置 JSON 引用解析失败", ex);
            }
            if (node == null || !node.isObject()) {
                throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "INVALID_MODEL_CONFIG", "模型配置 JSON 必须为对象");
            }

            Iterator<String> fieldNames = node.fieldNames();
            while (fieldNames.hasNext()) {
                String key = fieldNames.next();
                if ("apiKeyEnv".equalsIgnoreCase(key)) {
                    throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "ENV_SECRET_REF_FORBIDDEN",
                            "禁止在模型配置中使用 apiKeyEnv 引用服务端环境变量，请通过专用 apiKey 字段加密保存");
                }
                if (!ALLOWED_JSON_KEYS.contains(key)) {
                    String valText = node.get(key) != null ? node.get(key).toString() : "";
                    if (SECRET_KEY_PATTERN.matcher(key).matches() || PLAINTEXT_SECRET_PATTERN.matcher(valText).find()) {
                        throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "PLAINTEXT_SECRET_FORBIDDEN",
                                "禁止在 configRef 中保存明文密钥或凭据字段，请通过专用 apiKey 字段加密保存");
                    }
                    throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "UNSUPPORTED_CONFIG_FIELD",
                            "configRef 包含未定义字段: " + key + "，仅允许 endpoint、model、readTimeoutMs");
                }
            }

            if (node.hasNonNull("endpoint") && node.hasNonNull("baseUrl")) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_MODEL_CONFIG", "endpoint 与 baseUrl 不能同时提供");
            }

            JsonNode endpointNode = node.hasNonNull("endpoint") ? node.get("endpoint") : node.get("baseUrl");
            if (endpointNode == null || !endpointNode.isTextual() || endpointNode.asText().isBlank()) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_MODEL_CONFIG", "模型配置必须提供有效的 endpoint 地址");
            }
            String cleanEndpoint = validateEndpointUrl(endpointNode.asText());

            String cleanModel = null;
            if (node.hasNonNull("model")) {
                cleanModel = validateModelName(node.get("model"));
            }

            Integer cleanTimeout = null;
            if (node.hasNonNull("readTimeoutMs")) {
                cleanTimeout = validateReadTimeout(node.get("readTimeoutMs"));
            }

            Map<String, Object> canonicalMap = new LinkedHashMap<>();
            canonicalMap.put("endpoint", cleanEndpoint);
            if (cleanModel != null) {
                canonicalMap.put("model", cleanModel);
            }
            if (cleanTimeout != null) {
                canonicalMap.put("readTimeoutMs", cleanTimeout);
            }
            String canonical = serializeJson(objectMapper, canonicalMap);
            return new ValidatedConfig(canonical, new ParsedConfigRef(cleanEndpoint, cleanModel, cleanTimeout, null));
        }

        if (PLAINTEXT_SECRET_PATTERN.matcher(trimmed).find()) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "PLAINTEXT_SECRET_FORBIDDEN",
                    "禁止在 configRef 中保存明文密钥，请通过专用 apiKey 字段加密保存");
        }
        throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "INVALID_MODEL_CONFIG",
                "configRef 必须为合法 JSON 对象（endpoint/model/readTimeoutMs）或 builtin:// 引用");
    }

    public static ParsedConfigRef parseForInference(ObjectMapper objectMapper, String storedConfigRef) {
        if (storedConfigRef == null || storedConfigRef.isBlank()) {
            return new ParsedConfigRef(null, null, null, null);
        }
        String trimmed = storedConfigRef.trim();
        if (trimmed.startsWith("builtin://")) {
            return new ParsedConfigRef(null, null, null, trimmed);
        }
        if (isHttpUrlPrefix(trimmed)) {
            return new ParsedConfigRef(validateEndpointUrl(trimmed), null, null, null);
        }
        if (trimmed.startsWith("{")) {
            JsonNode node;
            try {
                node = objectMapper.readTree(trimmed);
            } catch (Exception ex) {
                throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "INVALID_MODEL_CONFIG", "模型配置 JSON 引用解析失败", ex);
            }
            if (node == null || !node.isObject()) {
                throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "INVALID_MODEL_CONFIG", "模型配置 JSON 必须为对象");
            }
            String endpoint = null;
            JsonNode epNode = node.hasNonNull("endpoint") ? node.get("endpoint") : node.get("baseUrl");
            if (epNode != null && epNode.isTextual() && !epNode.asText().isBlank()) {
                endpoint = validateEndpointUrl(epNode.asText());
            }
            String model = node.hasNonNull("model") && node.get("model").isTextual()
                    ? node.get("model").asText().trim()
                    : null;
            Integer timeout = node.has("readTimeoutMs") && node.get("readTimeoutMs").isIntegralNumber()
                    ? Math.max(100, node.get("readTimeoutMs").asInt())
                    : null;
            return new ParsedConfigRef(endpoint, model, timeout, null);
        }
        return new ParsedConfigRef(null, null, null, null);
    }

    public static ParsedConfigRef sanitizeForView(ObjectMapper objectMapper, String storedConfigRef) {
        if (storedConfigRef == null || storedConfigRef.isBlank()) {
            return new ParsedConfigRef(null, null, null, null);
        }
        String trimmed = storedConfigRef.trim();
        if (trimmed.startsWith("builtin://")) {
            return (!trimmed.contains("..") && SAFE_BUILTIN_PATTERN.matcher(trimmed).matches())
                    ? new ParsedConfigRef(null, null, null, trimmed)
                    : new ParsedConfigRef(null, null, null, null);
        }
        if (isHttpUrlPrefix(trimmed)) {
            return new ParsedConfigRef(isSafeEndpointUrl(trimmed) ? trimmed : null, null, null, null);
        }
        if (trimmed.startsWith("{")) {
            try {
                JsonNode node = objectMapper.readTree(trimmed);
                if (node == null || !node.isObject()) {
                    return new ParsedConfigRef(null, null, null, null);
                }
                String safeEndpoint = null;
                JsonNode epNode = node.hasNonNull("endpoint") ? node.get("endpoint") : node.get("baseUrl");
                if (epNode != null && epNode.isTextual() && isSafeEndpointUrl(epNode.asText())) {
                    safeEndpoint = epNode.asText().trim();
                }
                String safeModel = null;
                if (node.hasNonNull("model") && isSafeModelName(node.get("model"))) {
                    safeModel = node.get("model").asText().trim();
                }
                Integer safeTimeout = null;
                if (node.has("readTimeoutMs") && node.get("readTimeoutMs").isIntegralNumber()) {
                    int val = node.get("readTimeoutMs").asInt();
                    if (val >= 100 && val <= 120000) {
                        safeTimeout = val;
                    }
                }
                return new ParsedConfigRef(safeEndpoint, safeModel, safeTimeout, null);
            } catch (Exception ignored) {
                return new ParsedConfigRef(null, null, null, null);
            }
        }
        return new ParsedConfigRef(null, null, null, null);
    }

    public static String validateEndpointUrl(String rawUrl) {
        if (rawUrl == null || rawUrl.isBlank()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_MODEL_CONFIG", "模型接口地址不能为空");
        }
        String trimmed = rawUrl.trim();
        if (PLAINTEXT_SECRET_PATTERN.matcher(trimmed).find()) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "PLAINTEXT_SECRET_FORBIDDEN",
                    "禁止在模型接口地址中嵌入密钥或凭据");
        }
        if (!isHttpUrlPrefix(trimmed)) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "INVALID_MODEL_CONFIG",
                    "模型接口地址必须以 http:// 或 https:// 开头");
        }
        URI uri;
        try {
            uri = URI.create(trimmed);
        } catch (IllegalArgumentException ex) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "INVALID_MODEL_CONFIG", "模型接口地址格式不合法", ex);
        }
        String scheme = uri.getScheme();
        if (scheme == null || (!"http".equalsIgnoreCase(scheme) && !"https".equalsIgnoreCase(scheme))) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "INVALID_MODEL_CONFIG", "仅支持 http 或 https 协议");
        }
        if (uri.getRawUserInfo() != null || (uri.getRawAuthority() != null && uri.getRawAuthority().contains("@"))) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "PLAINTEXT_SECRET_FORBIDDEN",
                    "模型接口地址禁止包含内嵌认证信息（userInfo）");
        }
        if (uri.getRawQuery() != null || uri.getRawFragment() != null
                || trimmed.contains("?") || trimmed.contains("#")) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "PLAINTEXT_SECRET_FORBIDDEN",
                    "模型接口地址禁止携带查询参数（query）或片段（fragment）");
        }
        if (uri.getHost() == null || uri.getHost().isBlank()) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "INVALID_MODEL_CONFIG", "模型接口地址缺少有效主机名");
        }
        return trimmed;
    }

    public static boolean isSameOrigin(String urlA, String urlB) {
        if (urlA == null || urlB == null || urlA.isBlank() || urlB.isBlank()) {
            return false;
        }
        try {
            URI a = URI.create(urlA.trim());
            URI b = URI.create(urlB.trim());
            if (a.getScheme() == null || b.getScheme() == null
                    || a.getHost() == null || b.getHost() == null) {
                return false;
            }
            if (!a.getScheme().equalsIgnoreCase(b.getScheme()) || !a.getHost().equalsIgnoreCase(b.getHost())) {
                return false;
            }
            return effectivePort(a) == effectivePort(b);
        } catch (Exception ex) {
            return false;
        }
    }

    private static int effectivePort(URI uri) {
        if (uri.getPort() >= 0) {
            return uri.getPort();
        }
        return "https".equalsIgnoreCase(uri.getScheme()) ? 443 : 80;
    }

    private static boolean isHttpUrlPrefix(String s) {
        String lower = s.toLowerCase(Locale.ROOT);
        return lower.startsWith("http://") || lower.startsWith("https://");
    }

    private static boolean isSafeEndpointUrl(String raw) {
        try {
            validateEndpointUrl(raw);
            return true;
        } catch (ApiException ex) {
            return false;
        }
    }

    private static String validateModelName(JsonNode modelNode) {
        if (!modelNode.isTextual() || modelNode.asText().isBlank()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_MODEL_CONFIG", "model 字段必须为非空字符串");
        }
        String trimmed = modelNode.asText().trim();
        if (PLAINTEXT_SECRET_PATTERN.matcher(trimmed).find()) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "PLAINTEXT_SECRET_FORBIDDEN",
                    "model 字段禁止包含密钥特征串");
        }
        if (trimmed.length() > 128 || trimmed.chars().anyMatch(c -> Character.isWhitespace(c) || Character.isISOControl(c))) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "INVALID_MODEL_CONFIG",
                    "model 字段长度不得超过 128 且不得包含空白或控制字符");
        }
        return trimmed;
    }

    private static boolean isSafeModelName(JsonNode modelNode) {
        try {
            validateModelName(modelNode);
            return true;
        } catch (ApiException ex) {
            return false;
        }
    }

    private static int validateReadTimeout(JsonNode timeoutNode) {
        if (!timeoutNode.isIntegralNumber()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_MODEL_CONFIG", "readTimeoutMs 必须为整数");
        }
        int val = timeoutNode.asInt();
        if (val < 100 || val > 120000) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "INVALID_MODEL_CONFIG",
                    "readTimeoutMs 必须介于 100 与 120000 毫秒之间");
        }
        return val;
    }

    private static String serializeJson(ObjectMapper mapper, Map<String, Object> map) {
        try {
            return mapper.writeValueAsString(map);
        } catch (Exception ex) {
            throw new ApiException(HttpStatus.INTERNAL_SERVER_ERROR, "SERIALIZATION_ERROR", "模型配置序列化失败", ex);
        }
    }

    public record ParsedConfigRef(String endpoint, String model, Integer readTimeoutMs, String builtinRef) {
        public boolean isBuiltin() {
            return builtinRef != null && !builtinRef.isBlank();
        }
    }

    public record ValidatedConfig(String canonicalJsonOrBuiltin, ParsedConfigRef parsed) {
    }
}

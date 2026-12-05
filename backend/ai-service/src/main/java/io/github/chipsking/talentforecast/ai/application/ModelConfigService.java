package io.github.chipsking.talentforecast.ai.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.chipsking.talentforecast.ai.domain.ApiException;
import io.github.chipsking.talentforecast.ai.domain.ModelConfigRefCodec;
import io.github.chipsking.talentforecast.ai.infrastructure.persistence.ModelConfigMapper;
import io.github.chipsking.talentforecast.ai.infrastructure.security.ApiKeyCipher;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;

@Service
public class ModelConfigService {

    private final ModelConfigMapper mapper;
    private final ApiKeyCipher apiKeyCipher;
    private final ObjectMapper objectMapper;

    public ModelConfigService(ModelConfigMapper mapper,
                              ApiKeyCipher apiKeyCipher,
                              ObjectMapper objectMapper) {
        this.mapper = mapper;
        this.apiKeyCipher = apiKeyCipher;
        this.objectMapper = objectMapper;
    }

    public List<ModelConfigVersionView> list(String capabilityCode) {
        byte[] capBytes = (capabilityCode == null || capabilityCode.isBlank())
                ? null
                : capabilityCode.trim().toUpperCase(Locale.ROOT).getBytes(StandardCharsets.UTF_8);
        return mapper.listModelConfigs(capBytes).stream().map(this::toView).toList();
    }

    public ModelConfigVersionView getById(long id) {
        ModelConfigMapper.ModelConfigRow row = mapper.findModelConfigById(id);
        if (row == null) {
            throw new ApiException(HttpStatus.NOT_FOUND, "MODEL_CONFIG_NOT_FOUND", "模型配置版本不存在: " + id);
        }
        return toView(row);
    }

    public ModelConfigMapper.ModelConfigRow requireActiveConfig(long id, String expectedCapabilityCode) {
        ModelConfigMapper.ModelConfigRow row = mapper.findModelConfigById(id);
        if (row == null) {
            throw new ApiException(HttpStatus.NOT_FOUND, "MODEL_CONFIG_NOT_FOUND", "模型配置版本不存在: " + id);
        }
        if (!"ACTIVE".equalsIgnoreCase(row.stateCode())) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "MODEL_CONFIG_INACTIVE", "模型配置版本未启用: " + id);
        }
        if (expectedCapabilityCode != null && !expectedCapabilityCode.equalsIgnoreCase(row.capabilityCode())) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "MODEL_CAPABILITY_MISMATCH",
                    "模型配置能力类型不匹配，期望 " + expectedCapabilityCode + "，实际为 " + row.capabilityCode());
        }
        return row;
    }

    public String resolveDecryptedApiKey(ModelConfigMapper.ModelConfigRow row) {
        if (row == null || row.apiKeyCiphertext() == null || row.apiKeyCiphertext().isBlank()) {
            return null;
        }
        return apiKeyCipher.decrypt(row.apiKeyCiphertext());
    }

    public ModelConfigVersionView register(String capabilityCode,
                                           String modelKey,
                                           String versionKey,
                                           String configRef,
                                           String stateCode,
                                           String apiKey) {
        if (capabilityCode == null || capabilityCode.isBlank()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_CAPABILITY", "能力编码不能为空");
        }
        ModelConfigMapper.CapabilityRow cap = mapper.findCapabilityByCode(
                capabilityCode.trim().toUpperCase(Locale.ROOT).getBytes(StandardCharsets.UTF_8));
        if (cap == null) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "UNKNOWN_CAPABILITY", "未登记的 AI 能力编码: " + capabilityCode);
        }
        String validatedRef = ModelConfigRefCodec
                .validateAndNormalize(objectMapper, configRef, capabilityCode)
                .canonicalJsonOrBuiltin();
        String normalizedState = normalizeStateCode(stateCode, "ACTIVE");

        String ciphertext = null;
        String masked = null;
        if (apiKey != null && !apiKey.isBlank()) {
            String trimmedKey = apiKey.trim();
            ciphertext = apiKeyCipher.encrypt(trimmedKey);
            masked = ApiKeyCipher.mask(trimmedKey);
        }

        ModelConfigMapper.NewModelConfigRow row = new ModelConfigMapper.NewModelConfigRow(
                cap.id(),
                modelKey.trim().getBytes(StandardCharsets.UTF_8),
                versionKey.trim().getBytes(StandardCharsets.UTF_8),
                validatedRef,
                normalizedState,
                ciphertext,
                masked
        );
        try {
            mapper.insertModelConfig(row);
        } catch (DuplicateKeyException ex) {
            throw new ApiException(HttpStatus.CONFLICT, "MODEL_CONFIG_EXISTS", "相同能力、模型与版本标识的配置已存在", ex);
        }
        return getById(row.getId());
    }

    public ModelConfigVersionView update(long id,
                                         String configRef,
                                         String stateCode,
                                         String apiKey,
                                         Boolean clearApiKey) {
        ModelConfigMapper.ModelConfigRow existing = mapper.findModelConfigById(id);
        if (existing == null) {
            throw new ApiException(HttpStatus.NOT_FOUND, "MODEL_CONFIG_NOT_FOUND", "模型配置版本不存在: " + id);
        }

        ModelConfigRefCodec.ValidatedConfig nextValidated = configRef != null
                ? ModelConfigRefCodec.validateAndNormalize(objectMapper, configRef, existing.capabilityCode())
                : null;
        String nextConfigRef = nextValidated != null
                ? nextValidated.canonicalJsonOrBuiltin()
                : existing.configRef();
        String nextStateCode = normalizeStateCode(stateCode, existing.stateCode());

        boolean hasNewKey = apiKey != null && !apiKey.isBlank();
        boolean shouldClear = Boolean.TRUE.equals(clearApiKey);
        if (hasNewKey && shouldClear) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_API_KEY_UPDATE", "不能同时提供新的 API Key 并要求清空密钥");
        }

        boolean existingHasKey = existing.apiKeyCiphertext() != null && !existing.apiKeyCiphertext().isBlank();
        if (existingHasKey && nextValidated != null && !hasNewKey && !shouldClear) {
            ModelConfigRefCodec.ParsedConfigRef existingParsed =
                    ModelConfigRefCodec.sanitizeForView(objectMapper, existing.configRef());
            ModelConfigRefCodec.ParsedConfigRef nextParsed = nextValidated.parsed();
            boolean sameBuiltin = existingParsed.isBuiltin() && nextParsed.isBuiltin();
            boolean sameEndpointOrigin = !existingParsed.isBuiltin()
                    && !nextParsed.isBuiltin()
                    && ModelConfigRefCodec.isSameOrigin(existingParsed.endpoint(), nextParsed.endpoint());
            if (!sameBuiltin && !sameEndpointOrigin) {
                throw new ApiException(
                        HttpStatus.UNPROCESSABLE_ENTITY,
                        "API_KEY_RESET_REQUIRED",
                        "更换模型接口地址来源（协议/主机/端口）时不能沿用旧 API Key，请明确填写新 API Key 或勾选清空旧密钥"
                );
            }
        }

        String nextCiphertext = existing.apiKeyCiphertext();
        String nextMasked = existing.apiKeyMasked();
        if (shouldClear) {
            nextCiphertext = null;
            nextMasked = null;
        } else if (hasNewKey) {
            String trimmedKey = apiKey.trim();
            nextCiphertext = apiKeyCipher.encrypt(trimmedKey);
            nextMasked = ApiKeyCipher.mask(trimmedKey);
        }

        mapper.updateModelConfig(id, nextConfigRef, nextStateCode, nextCiphertext, nextMasked);
        return getById(id);
    }

    private static String normalizeStateCode(String stateCode, String fallback) {
        String normalizedState = (stateCode == null || stateCode.isBlank())
                ? fallback
                : stateCode.trim().toUpperCase(Locale.ROOT);
        if (!"ACTIVE".equals(normalizedState) && !"DISABLED".equals(normalizedState)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_STATE_CODE", "不支持的配置状态: " + stateCode);
        }
        return normalizedState;
    }

    private ModelConfigVersionView toView(ModelConfigMapper.ModelConfigRow r) {
        ModelConfigRefCodec.ParsedConfigRef safe = ModelConfigRefCodec.sanitizeForView(objectMapper, r.configRef());
        boolean hasApiKey = r.apiKeyCiphertext() != null && !r.apiKeyCiphertext().isBlank();
        return new ModelConfigVersionView(
                String.valueOf(r.id()),
                r.capabilityCode(),
                r.capabilityName(),
                r.modelKey(),
                r.versionKey(),
                safe.endpoint(),
                safe.model(),
                safe.readTimeoutMs(),
                safe.builtinRef(),
                r.stateCode(),
                hasApiKey,
                hasApiKey ? r.apiKeyMasked() : null
        );
    }

    public record ModelConfigVersionView(
            String modelConfigVersionId,
            String capabilityCode,
            String capabilityName,
            String modelKey,
            String versionKey,
            String endpoint,
            String model,
            Integer readTimeoutMs,
            String builtinRef,
            String stateCode,
            boolean hasApiKey,
            String apiKeyMasked
    ) {
    }
}

package io.github.chipsking.talentforecast.ai.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.chipsking.talentforecast.ai.domain.ApiException;
import io.github.chipsking.talentforecast.ai.domain.ForecastBaselineEngine;
import io.github.chipsking.talentforecast.ai.domain.PromptContractValidator;
import io.github.chipsking.talentforecast.ai.domain.PromptTemplateRegistry;
import io.github.chipsking.talentforecast.ai.infrastructure.http.LlmHttpAdapter;
import io.github.chipsking.talentforecast.ai.infrastructure.persistence.ModelConfigMapper;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

@Service
public class AiInferenceService {

    private final ModelConfigService modelConfigService;
    private final LlmHttpAdapter llmHttpAdapter;
    private final PromptContractValidator contractValidator;
    private final ForecastBaselineEngine forecastEngine;
    private final ObjectMapper objectMapper;

    public AiInferenceService(ModelConfigService modelConfigService,
                              LlmHttpAdapter llmHttpAdapter,
                              PromptContractValidator contractValidator,
                              ForecastBaselineEngine forecastEngine,
                              ObjectMapper objectMapper) {
        this.modelConfigService = modelConfigService;
        this.llmHttpAdapter = llmHttpAdapter;
        this.contractValidator = contractValidator;
        this.forecastEngine = forecastEngine;
        this.objectMapper = objectMapper;
    }

    public SkillExtractResult extractSkills(long modelConfigVersionId,
                                            String postingId,
                                            String originalJobName,
                                            String jobDescription) {
        if (originalJobName == null || originalJobName.isBlank()
                || jobDescription == null || jobDescription.isBlank()) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "INSUFFICIENT_POSTING_TEXT",
                    "岗位名称或职位描述为空，无法执行 T-01 技能抽取");
        }
        ModelConfigMapper.ModelConfigRow cfg = modelConfigService.requireActiveConfig(
                modelConfigVersionId, "SKILL_EXTRACTION");
        String decryptedApiKey = modelConfigService.resolveDecryptedApiKey(cfg);

        String userPayload = serializeJson(Map.of(
                "originalJobName", originalJobName,
                "jobDescription", jobDescription
        ));
        String rawOutput = llmHttpAdapter.invokeChatCompletion(
                cfg.modelKey(), cfg.configRef(), decryptedApiKey, PromptTemplateRegistry.T01_SYSTEM_PROMPT, userPayload);
        List<PromptContractValidator.ExtractedSkillItem> skills = contractValidator.validateSkillExtraction(
                rawOutput, originalJobName, jobDescription);
        return new SkillExtractResult(
                String.valueOf(cfg.id()),
                PromptTemplateRegistry.T01_CODE,
                PromptTemplateRegistry.T01_VERSION,
                cfg.versionKey(),
                skills
        );
    }

    public SkillTagMapResult mapSkillTag(long modelConfigVersionId,
                                         String rawSkillName,
                                         String category,
                                         String evidence,
                                         List<PromptContractValidator.TagCandidate> candidates) {
        if (rawSkillName == null || rawSkillName.isBlank()
                || evidence == null || evidence.isBlank()
                || candidates == null || candidates.isEmpty()) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "INVALID_TAG_MAP_INPUT",
                    "T-02 标准标签映射建议要求非空原词、引文与候选集合");
        }
        ModelConfigMapper.ModelConfigRow cfg = modelConfigService.requireActiveConfig(
                modelConfigVersionId, "SKILL_TAG_MAPPING");
        String decryptedApiKey = modelConfigService.resolveDecryptedApiKey(cfg);

        String userPayload = serializeJson(Map.of(
                "rawSkillName", rawSkillName,
                "category", category,
                "evidence", evidence,
                "candidates", candidates
        ));
        String rawOutput = llmHttpAdapter.invokeChatCompletion(
                cfg.modelKey(), cfg.configRef(), decryptedApiKey, PromptTemplateRegistry.T02_SYSTEM_PROMPT, userPayload);
        PromptContractValidator.TagMappingResult validated = contractValidator.validateSkillTagMapping(rawOutput, candidates);
        return new SkillTagMapResult(
                String.valueOf(cfg.id()),
                PromptTemplateRegistry.T02_CODE,
                PromptTemplateRegistry.T02_VERSION,
                cfg.versionKey(),
                validated.suggestedSkillId(),
                validated.reason()
        );
    }

    public FieldMapResult mapFields(long modelConfigVersionId,
                                    List<PromptContractValidator.HeaderItem> headers,
                                    Map<String, String> databaseFields,
                                    List<String> reservedFields) {
        if (headers == null || headers.isEmpty() || databaseFields == null || databaseFields.isEmpty()) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "INVALID_FIELD_MAP_INPUT",
                    "T-03 字段映射建议要求非空待匹配表头与目标字段字典");
        }
        ModelConfigMapper.ModelConfigRow cfg = modelConfigService.requireActiveConfig(
                modelConfigVersionId, "FIELD_MAPPING");
        String decryptedApiKey = modelConfigService.resolveDecryptedApiKey(cfg);

        String userPayload = serializeJson(Map.of(
                "headers", headers,
                "databaseFields", databaseFields,
                "reservedFields", reservedFields == null ? List.of() : reservedFields
        ));
        String rawOutput = llmHttpAdapter.invokeChatCompletion(
                cfg.modelKey(), cfg.configRef(), decryptedApiKey, PromptTemplateRegistry.T03_SYSTEM_PROMPT, userPayload);
        List<PromptContractValidator.FieldMappingItem> mappings = contractValidator.validateFieldMapping(
                rawOutput, headers, databaseFields, reservedFields);
        return new FieldMapResult(
                String.valueOf(cfg.id()),
                PromptTemplateRegistry.T03_CODE,
                PromptTemplateRegistry.T03_VERSION,
                cfg.versionKey(),
                mappings
        );
    }

    private String serializeJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception ex) {
            throw new ApiException(HttpStatus.INTERNAL_SERVER_ERROR, "SERIALIZATION_ERROR", "请求序列化失败", ex);
        }
    }

    public record SkillExtractResult(
            String modelConfigVersionId,
            String templateCode,
            String templateVersion,
            String versionKey,
            List<PromptContractValidator.ExtractedSkillItem> skills
    ) {}

    public record SkillTagMapResult(
            String modelConfigVersionId,
            String templateCode,
            String templateVersion,
            String versionKey,
            String suggestedSkillId,
            String reason
    ) {}

    public record FieldMapResult(
            String modelConfigVersionId,
            String templateCode,
            String templateVersion,
            String versionKey,
            List<PromptContractValidator.FieldMappingItem> mappings
    ) {}

    public ReportSummaryResult selectReportSummaryFacts(long modelConfigVersionId,
                                                        List<PromptContractValidator.ReportFactItem> facts) {
        if (facts == null || facts.isEmpty()) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "MISSING_REPORT_FACTS",
                    "T-05 报告摘要生成至少需要一条已核验事实");
        }
        ModelConfigMapper.ModelConfigRow cfg = modelConfigService.requireActiveConfig(
                modelConfigVersionId, "REPORT_SUMMARY");
        String decryptedApiKey = modelConfigService.resolveDecryptedApiKey(cfg);
        String userPayload = serializeJson(Map.of("facts", facts));
        String rawOutput = llmHttpAdapter.invokeChatCompletion(
                cfg.modelKey(), cfg.configRef(), decryptedApiKey, PromptTemplateRegistry.T05_SYSTEM_PROMPT, userPayload);
        List<String> selectedIds = contractValidator.validateReportSummary(rawOutput, facts);
        return new ReportSummaryResult(
                String.valueOf(cfg.id()),
                PromptTemplateRegistry.T05_CODE,
                PromptTemplateRegistry.T05_VERSION,
                cfg.versionKey(),
                selectedIds
        );
    }

    public record ReportSummaryResult(
            String modelConfigVersionId,
            String templateCode,
            String templateVersion,
            String versionKey,
            List<String> factIds
    ) {}

    public ForecastBatchResult runForecast(long modelConfigVersionId,
                                           List<ForecastSeriesInput> seriesList,
                                           int horizonMonths,
                                           int minPeriods,
                                           BigDecimal momAlertThreshold) {
        if (seriesList == null || seriesList.isEmpty()) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "EMPTY_FORECAST_INPUT", "预测输入观测序列不能为空");
        }
        ModelConfigMapper.ModelConfigRow cfg = modelConfigService.requireActiveConfig(
                modelConfigVersionId, "DEMAND_FORECAST");
        List<ForecastSeriesOutput> outputs = new java.util.ArrayList<>();
        for (ForecastSeriesInput input : seriesList) {
            List<ForecastBaselineEngine.ForecastPoint> points = forecastEngine.forecastSeries(
                    cfg.modelKey(), input.observations(), horizonMonths, minPeriods, momAlertThreshold);
            outputs.add(new ForecastSeriesOutput(
                    input.dimensionKey(),
                    input.standardJobId(),
                    input.skillId(),
                    input.regionId(),
                    points
            ));
        }
        return new ForecastBatchResult(String.valueOf(cfg.id()), cfg.modelKey(), cfg.versionKey(), outputs);
    }

    public ForecastEvalBatchResult evaluateForecastHoldout(long modelConfigVersionId,
                                                           List<HoldoutSeriesInput> seriesList,
                                                           int minPeriods) {
        if (seriesList == null || seriesList.isEmpty()) {
            return new ForecastEvalBatchResult(String.valueOf(modelConfigVersionId), "UNKNOWN", "v1",
                    0, null, "无可配对评估的历史序列");
        }
        ModelConfigMapper.ModelConfigRow cfg = modelConfigService.requireActiveConfig(
                modelConfigVersionId, "DEMAND_FORECAST");
        int totalPairs = 0;
        BigDecimal totalAbsError = BigDecimal.ZERO;
        List<String> notes = new java.util.ArrayList<>();
        for (HoldoutSeriesInput s : seriesList) {
            ForecastBaselineEngine.HoldoutEvaluation eval = forecastEngine.evaluateHoldout(
                    cfg.modelKey(), s.dimensionKey(), s.trainObservations(), s.holdoutActuals(), minPeriods);
            if (eval.pairCount() > 0 && eval.mae() != null) {
                totalPairs += eval.pairCount();
                totalAbsError = totalAbsError.add(eval.mae().multiply(BigDecimal.valueOf(eval.pairCount())));
            }
            notes.add(s.dimensionKey() + ":" + eval.basisNote());
        }
        BigDecimal overallMae = totalPairs == 0
                ? null
                : totalAbsError.divide(BigDecimal.valueOf(totalPairs), 6, java.math.RoundingMode.HALF_UP);
        return new ForecastEvalBatchResult(
                String.valueOf(cfg.id()),
                cfg.modelKey(),
                cfg.versionKey(),
                totalPairs,
                overallMae,
                String.join(" | ", notes)
        );
    }

    public record ForecastSeriesInput(
            String dimensionKey,
            String standardJobId,
            String skillId,
            String regionId,
            List<ForecastBaselineEngine.MonthObservation> observations
    ) {}

    public record ForecastSeriesOutput(
            String dimensionKey,
            String standardJobId,
            String skillId,
            String regionId,
            List<ForecastBaselineEngine.ForecastPoint> points
    ) {}

    public record ForecastBatchResult(
            String modelConfigVersionId,
            String modelKey,
            String versionKey,
            List<ForecastSeriesOutput> series
    ) {}

    public record HoldoutSeriesInput(
            String dimensionKey,
            List<ForecastBaselineEngine.MonthObservation> trainObservations,
            List<ForecastBaselineEngine.MonthObservation> holdoutActuals
    ) {}

    public record ForecastEvalBatchResult(
            String modelConfigVersionId,
            String modelKey,
            String versionKey,
            int pairCount,
            BigDecimal mae,
            String basisNote
    ) {}
}

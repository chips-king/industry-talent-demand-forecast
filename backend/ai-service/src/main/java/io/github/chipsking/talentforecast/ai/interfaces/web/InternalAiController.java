package io.github.chipsking.talentforecast.ai.interfaces.web;

import io.github.chipsking.talentforecast.ai.application.AiInferenceService;
import io.github.chipsking.talentforecast.ai.application.ModelConfigService;
import io.github.chipsking.talentforecast.ai.domain.ApiException;
import io.github.chipsking.talentforecast.ai.domain.ForecastBaselineEngine;
import io.github.chipsking.talentforecast.ai.domain.PromptContractValidator;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/internal/v1")
public class InternalAiController {

    private final ModelConfigService modelConfigService;
    private final AiInferenceService aiInferenceService;

    public InternalAiController(ModelConfigService modelConfigService,
                              AiInferenceService aiInferenceService) {
        this.modelConfigService = modelConfigService;
        this.aiInferenceService = aiInferenceService;
    }

    @GetMapping("/model-config-versions/{id}")
    public ResponseEntity<ModelConfigService.ModelConfigVersionView> getModelConfig(@PathVariable long id) {
        return ResponseEntity.ok(modelConfigService.getById(id));
    }

    @PostMapping("/ai/skill-extract")
    public ResponseEntity<AiInferenceService.SkillExtractResult> extractSkills(
            @Valid @RequestBody SkillExtractCommand cmd) {
        long configId = parseId(cmd.modelConfigVersionId());
        return ResponseEntity.ok(aiInferenceService.extractSkills(
                configId, cmd.postingId(), cmd.originalJobName(), cmd.jobDescription()));
    }

    @PostMapping("/ai/skill-tag-map")
    public ResponseEntity<AiInferenceService.SkillTagMapResult> mapSkillTag(
            @Valid @RequestBody SkillTagMapCommand cmd) {
        long configId = parseId(cmd.modelConfigVersionId());
        return ResponseEntity.ok(aiInferenceService.mapSkillTag(
                configId, cmd.rawSkillName(), cmd.category(), cmd.evidence(), cmd.candidates()));
    }

    @PostMapping("/ai/field-map")
    public ResponseEntity<AiInferenceService.FieldMapResult> mapFields(
            @Valid @RequestBody FieldMapCommand cmd) {
        long configId = parseId(cmd.modelConfigVersionId());
        return ResponseEntity.ok(aiInferenceService.mapFields(
                configId, cmd.headers(), cmd.databaseFields(), cmd.reservedFields()));
    }

    @PostMapping("/ai/forecast")
    public ResponseEntity<AiInferenceService.ForecastBatchResult> runForecast(
            @Valid @RequestBody ForecastCommand cmd) {
        long configId = parseId(cmd.modelConfigVersionId());
        int horizon = cmd.horizonMonths() == null ? 1 : cmd.horizonMonths();
        int minPeriods = cmd.minPeriods() == null ? 3 : cmd.minPeriods();
        return ResponseEntity.ok(aiInferenceService.runForecast(
                configId, cmd.seriesList(), horizon, minPeriods, cmd.momAlertThreshold()));
    }

    @PostMapping("/ai/forecast-evaluate")
    public ResponseEntity<AiInferenceService.ForecastEvalBatchResult> evaluateForecast(
            @Valid @RequestBody ForecastEvalCommand cmd) {
        long configId = parseId(cmd.modelConfigVersionId());
        int minPeriods = cmd.minPeriods() == null ? 3 : cmd.minPeriods();
        return ResponseEntity.ok(aiInferenceService.evaluateForecastHoldout(
                configId, cmd.seriesList(), minPeriods));
    }

    @PostMapping("/ai/report-summary")
    public ResponseEntity<AiInferenceService.ReportSummaryResult> selectReportSummaryFacts(
            @Valid @RequestBody ReportSummaryCommand cmd) {
        long configId = parseId(cmd.modelConfigVersionId());
        return ResponseEntity.ok(aiInferenceService.selectReportSummaryFacts(configId, cmd.facts()));
    }

    private static long parseId(String raw) {
        try {
            return Long.parseLong(raw.trim());
        } catch (Exception ex) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_MODEL_CONFIG_ID", "modelConfigVersionId 格式无效");
        }
    }

    public record SkillExtractCommand(
            @NotBlank(message = "modelConfigVersionId 不能为空") String modelConfigVersionId,
            String postingId,
            String originalJobName,
            String jobDescription
    ) {}

    public record SkillTagMapCommand(
            @NotBlank(message = "modelConfigVersionId 不能为空") String modelConfigVersionId,
            String rawSkillName,
            String category,
            String evidence,
            List<PromptContractValidator.TagCandidate> candidates
    ) {}

    public record FieldMapCommand(
            @NotBlank(message = "modelConfigVersionId 不能为空") String modelConfigVersionId,
            List<PromptContractValidator.HeaderItem> headers,
            Map<String, String> databaseFields,
            List<String> reservedFields
    ) {}

    public record ForecastCommand(
            @NotBlank(message = "modelConfigVersionId 不能为空") String modelConfigVersionId,
            List<AiInferenceService.ForecastSeriesInput> seriesList,
            Integer horizonMonths,
            Integer minPeriods,
            BigDecimal momAlertThreshold
    ) {}

    public record ForecastEvalCommand(
            @NotBlank(message = "modelConfigVersionId 不能为空") String modelConfigVersionId,
            List<AiInferenceService.HoldoutSeriesInput> seriesList,
            Integer minPeriods
    ) {}

    public record ReportSummaryCommand(
            @NotBlank(message = "modelConfigVersionId 不能为空") String modelConfigVersionId,
            List<PromptContractValidator.ReportFactItem> facts
    ) {}
}

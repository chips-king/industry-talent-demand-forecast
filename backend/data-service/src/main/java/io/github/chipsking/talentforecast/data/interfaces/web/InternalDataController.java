package io.github.chipsking.talentforecast.data.interfaces.web;

import io.github.chipsking.talentforecast.data.application.ForecastService;
import io.github.chipsking.talentforecast.data.application.ReportService;
import io.github.chipsking.talentforecast.data.application.SkillExtractionService;
import io.github.chipsking.talentforecast.data.domain.ApiException;
import io.github.chipsking.talentforecast.data.infrastructure.persistence.SkillMapper;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/internal/v1")
public class InternalDataController {

    private final ReportService reportService;
    private final ForecastService forecastService;
    private final SkillMapper skillMapper;

    public InternalDataController(ReportService reportService,
                                  ForecastService forecastService,
                                  SkillMapper skillMapper) {
        this.reportService = reportService;
        this.forecastService = forecastService;
        this.skillMapper = skillMapper;
    }

    @GetMapping("/reports/{reportId}")
    public ResponseEntity<ReportService.ReportView> getReport(@PathVariable long reportId) {
        return ResponseEntity.ok(reportService.getReport(reportId));
    }

    @GetMapping("/forecast-runs/{runId}")
    public ResponseEntity<JobView> getForecastRun(@PathVariable long runId) {
        return ResponseEntity.ok(forecastService.getRunStatus(runId));
    }

    @GetMapping("/skill-tags/{skillId}")
    public ResponseEntity<SkillExtractionService.SkillTagView> getSkillTag(@PathVariable long skillId) {
        SkillMapper.SkillTagRow tag = skillMapper.findSkillTagById(skillId);
        if (tag == null) {
            throw new ApiException(HttpStatus.NOT_FOUND, "SKILL_TAG_NOT_FOUND", "技能标签不存在: " + skillId);
        }
        return ResponseEntity.ok(new SkillExtractionService.SkillTagView(
                String.valueOf(tag.id()), tag.skillCode(), tag.skillName(), tag.kindCode(), tag.stateCode()));
    }
}

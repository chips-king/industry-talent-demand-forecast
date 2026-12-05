package io.github.chipsking.talentforecast.data.interfaces.web;

import io.github.chipsking.talentforecast.data.application.AnalyticsService;
import io.github.chipsking.talentforecast.data.infrastructure.persistence.AnalyticsMapper;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;

@RestController
@RequestMapping("/api/v1")
public class AnalyticsController {

    private final AnalyticsService analyticsService;

    public AnalyticsController(AnalyticsService analyticsService) {
        this.analyticsService = analyticsService;
    }

    @GetMapping("/postings")
    @PreAuthorize("hasAuthority('posting:read')")
    public ResponseEntity<PageView<AnalyticsService.PostingView>> queryPostings(
            @RequestParam(required = false) Long provinceId,
            @RequestParam(required = false) Long cityId,
            @RequestParam(required = false) Long enterpriseId,
            @RequestParam(required = false) Long standardJobId,
            @RequestParam(required = false) Long skillId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateFrom,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateTo,
            @RequestParam(required = false) String cursor,
            @RequestParam(defaultValue = "20") int limit) {
        AnalyticsMapper.FilterParams filter = new AnalyticsMapper.FilterParams(
                provinceId, cityId, enterpriseId, standardJobId, skillId, dateFrom, dateTo);
        return ResponseEntity.ok(analyticsService.queryPostings(filter, cursor, limit));
    }

    @GetMapping("/posting-analytics")
    @PreAuthorize("hasAuthority('posting:read')")
    public ResponseEntity<AnalyticsService.PostingAnalyticsView> getPostingAnalytics(
            @RequestParam(required = false) Long provinceId,
            @RequestParam(required = false) Long cityId,
            @RequestParam(required = false) Long enterpriseId,
            @RequestParam(required = false) Long standardJobId,
            @RequestParam(required = false) Long skillId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateFrom,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateTo) {
        return ResponseEntity.ok(analyticsService.getPostingAnalytics(new AnalyticsMapper.FilterParams(
                provinceId, cityId, enterpriseId, standardJobId, skillId, dateFrom, dateTo)));
    }

    @GetMapping("/skill-analytics")
    @PreAuthorize("hasAuthority('skill:read')")
    public ResponseEntity<AnalyticsService.SkillAnalyticsView> getSkillAnalytics(
            @RequestParam(required = false) Long provinceId,
            @RequestParam(required = false) Long cityId,
            @RequestParam(required = false) Long enterpriseId,
            @RequestParam(required = false) Long standardJobId,
            @RequestParam(required = false) Long skillId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateFrom,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateTo) {
        return ResponseEntity.ok(analyticsService.getSkillAnalytics(new AnalyticsMapper.FilterParams(
                provinceId, cityId, enterpriseId, standardJobId, skillId, dateFrom, dateTo)));
    }

    @GetMapping("/dashboard/overview")
    @PreAuthorize("hasAuthority('dashboard:read')")
    public ResponseEntity<AnalyticsService.DashboardOverviewView> getDashboardOverview(
            @RequestParam(required = false) Long provinceId,
            @RequestParam(required = false) Long cityId,
            @RequestParam(required = false) Long enterpriseId,
            @RequestParam(required = false) Long standardJobId,
            @RequestParam(required = false) Long skillId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateFrom,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateTo) {
        return ResponseEntity.ok(analyticsService.getDashboardOverview(new AnalyticsMapper.FilterParams(
                provinceId, cityId, enterpriseId, standardJobId, skillId, dateFrom, dateTo)));
    }
}

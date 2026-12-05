package io.github.chipsking.talentforecast.data.interfaces.web;

import io.github.chipsking.talentforecast.data.application.ForecastService;
import io.github.chipsking.talentforecast.data.domain.DataAuthPrincipal;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.MDC;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/forecast-runs")
public class ForecastController {

    private final ForecastService forecastService;

    public ForecastController(ForecastService forecastService) {
        this.forecastService = forecastService;
    }

    @PostMapping
    @PreAuthorize("hasAuthority('forecast:write')")
    public ResponseEntity<JobView> createForecastRun(
            @AuthenticationPrincipal DataAuthPrincipal actor,
            @RequestBody(required = false) ForecastService.ForecastRunCommand command,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            HttpServletRequest request) {
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(
                forecastService.submitForecastRun(actor, command, idempotencyKey, resolveRequestId(request)));
    }

    @GetMapping("/{runId}")
    @PreAuthorize("hasAuthority('forecast:read')")
    public ResponseEntity<JobView> getRunStatus(@PathVariable long runId) {
        return ResponseEntity.ok(forecastService.getRunStatus(runId));
    }

    @GetMapping("/{runId}/results")
    @PreAuthorize("hasAuthority('forecast:read')")
    public ResponseEntity<ForecastService.ForecastResultsView> getRunResults(
            @PathVariable long runId,
            @RequestParam(required = false) String range,
            @RequestParam(required = false) String cursor,
            @RequestParam(defaultValue = "100") int limit) {
        return ResponseEntity.ok(forecastService.getRunResults(runId, range, cursor, limit));
    }

    @PostMapping("/{runId}/evaluations")
    @PreAuthorize("hasAuthority('forecast:write')")
    public ResponseEntity<ForecastService.ForecastEvaluationView> evaluateRun(
            @PathVariable long runId,
            @RequestBody ForecastService.ForecastEvaluationCommand command) {
        return ResponseEntity.status(HttpStatus.CREATED).body(forecastService.evaluateRun(runId, command));
    }

    private static String resolveRequestId(HttpServletRequest request) {
        Object attr = request.getAttribute(RequestIdFilter.HEADER_NAME);
        if (attr != null) {
            return attr.toString();
        }
        String mdc = MDC.get(RequestIdFilter.MDC_KEY);
        return mdc != null ? mdc : "";
    }
}

package io.github.chipsking.talentforecast.ai.interfaces.web;

import io.github.chipsking.talentforecast.ai.application.ModelConfigService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1/model-config-versions")
public class ModelConfigController {

    private final ModelConfigService modelConfigService;

    public ModelConfigController(ModelConfigService modelConfigService) {
        this.modelConfigService = modelConfigService;
    }

    @GetMapping
    @PreAuthorize("hasAuthority('model_config:read')")
    public ResponseEntity<List<ModelConfigService.ModelConfigVersionView>> list(
            @RequestParam(required = false) String capabilityCode) {
        return ResponseEntity.ok(modelConfigService.list(capabilityCode));
    }

    @PostMapping
    @PreAuthorize("hasAuthority('model_config:write')")
    public ResponseEntity<ModelConfigService.ModelConfigVersionView> register(
            @Valid @RequestBody ModelConfigVersionRequest request) {
        ModelConfigService.ModelConfigVersionView created = modelConfigService.register(
                request.capabilityCode(),
                request.modelKey(),
                request.versionKey(),
                request.configRef(),
                request.stateCode(),
                request.apiKey()
        );
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasAuthority('model_config:write')")
    public ResponseEntity<ModelConfigService.ModelConfigVersionView> update(
            @PathVariable long id,
            @RequestBody ModelConfigVersionUpdateRequest request) {
        ModelConfigService.ModelConfigVersionView updated = modelConfigService.update(
                id,
                request.configRef(),
                request.stateCode(),
                request.apiKey(),
                request.clearApiKey()
        );
        return ResponseEntity.ok(updated);
    }

    public record ModelConfigVersionRequest(
            @NotBlank(message = "能力编码不能为空") String capabilityCode,
            @NotBlank(message = "模型标识不能为空") String modelKey,
            @NotBlank(message = "配置版本标识不能为空") String versionKey,
            @NotBlank(message = "模型配置引用不能为空") String configRef,
            String stateCode,
            String apiKey
    ) {
    }

    public record ModelConfigVersionUpdateRequest(
            String configRef,
            String stateCode,
            String apiKey,
            Boolean clearApiKey
    ) {
    }
}

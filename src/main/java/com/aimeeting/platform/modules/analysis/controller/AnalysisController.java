package com.aimeeting.platform.modules.analysis.controller;

import com.aimeeting.platform.modules.analysis.dto.AnalysisResponse;
import com.aimeeting.platform.modules.analysis.dto.AnalysisRevisionResponse;
import com.aimeeting.platform.modules.analysis.dto.CreateAnalysisRevisionRequest;
import com.aimeeting.platform.modules.analysis.service.AnalysisService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Validated
@RestController
@RequestMapping("/api/v1")
public class AnalysisController {

    private final AnalysisService analysisService;

    public AnalysisController(AnalysisService analysisService) {
        this.analysisService = analysisService;
    }

    @GetMapping("/meetings/{meetingId}/analysis/latest")
    public AnalysisResponse getLatest(@PathVariable @NotNull Long meetingId) {
        return analysisService.getLatestByMeetingId(meetingId);
    }

    @PostMapping("/analyses/{analysisId}/revisions")
    public AnalysisRevisionResponse revise(
            @PathVariable @NotNull Long analysisId,
            @Valid @RequestBody CreateAnalysisRevisionRequest request
    ) {
        return analysisService.revise(analysisId, request);
    }
}

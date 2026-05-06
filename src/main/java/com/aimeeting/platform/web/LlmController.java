package com.aimeeting.platform.web;

import com.aimeeting.platform.ai.domain.LlmRequest;
import com.aimeeting.platform.ai.domain.LlmResult;
import com.aimeeting.platform.ai.service.LlmAnalysisService;
import com.aimeeting.platform.web.dto.LlmAnalyzeRequest;
import com.aimeeting.platform.web.dto.LlmAnalyzeResponse;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/ai/llm")
public class LlmController {

    private final LlmAnalysisService llmAnalysisService;

    public LlmController(LlmAnalysisService llmAnalysisService) {
        this.llmAnalysisService = llmAnalysisService;
    }

    @PostMapping("/analyze")
    public LlmAnalyzeResponse analyze(@Valid @RequestBody LlmAnalyzeRequest request) {
        LlmResult result = llmAnalysisService.analyze(
                new LlmRequest(
                        request.systemPrompt(),
                        request.userPrompt(),
                        request.transcriptText(),
                        request.schemaVersion()
                )
        );

        return new LlmAnalyzeResponse(
                result.provider(),
                result.modelId(),
                result.schemaVersion(),
                result.structuredJson(),
                result.rawOutput(),
                result.promptTokens(),
                result.completionTokens(),
                result.totalTokens()
        );
    }
}

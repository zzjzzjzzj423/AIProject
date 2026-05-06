package com.aimeeting.platform.ai.service;

import com.aimeeting.platform.ai.domain.LlmRequest;
import com.aimeeting.platform.ai.domain.LlmResult;
import com.aimeeting.platform.ai.guard.AiCallType;
import com.aimeeting.platform.ai.guard.AiInvocationGuardService;
import com.aimeeting.platform.ai.provider.LlmProvider;
import com.aimeeting.platform.ai.provider.LlmProviderRouter;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Locale;

@Service
public class LlmAnalysisService {

    private final LlmProviderRouter llmProviderRouter;
    private final AiInvocationGuardService aiInvocationGuardService;

    public LlmAnalysisService(
            LlmProviderRouter llmProviderRouter,
            AiInvocationGuardService aiInvocationGuardService
    ) {
        this.llmProviderRouter = llmProviderRouter;
        this.aiInvocationGuardService = aiInvocationGuardService;
    }

    public LlmResult analyze(LlmRequest request) {
        LlmProvider provider = llmProviderRouter.activeProvider();
        return aiInvocationGuardService.executeWithGuard(
                AiCallType.LLM,
                provider.providerName(),
                buildRequestFingerprint(request),
                () -> provider.analyze(request)
        );
    }

    private String buildRequestFingerprint(LlmRequest request) {
        if (request == null) {
            return "none";
        }
        String payload = normalize(request.systemPrompt())
                + "|" + normalize(request.userPrompt())
                + "|" + normalize(request.transcriptText())
                + "|" + normalize(request.schemaVersion());
        return sha256Hex(payload);
    }

    private String normalize(String value) {
        if (!StringUtils.hasText(value)) {
            return "";
        }
        return value.trim().toLowerCase(Locale.ROOT);
    }

    private String sha256Hex(String input) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(input.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(hash.length * 2);
            for (byte b : hash) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 algorithm unavailable", ex);
        }
    }
}

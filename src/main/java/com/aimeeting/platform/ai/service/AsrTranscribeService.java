package com.aimeeting.platform.ai.service;

import com.aimeeting.platform.ai.domain.AsrRequest;
import com.aimeeting.platform.ai.domain.AsrResult;
import com.aimeeting.platform.ai.guard.AiCallType;
import com.aimeeting.platform.ai.guard.AiInvocationGuardService;
import com.aimeeting.platform.ai.provider.AsrProvider;
import com.aimeeting.platform.ai.provider.AsrProviderRouter;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Locale;

@Service
public class AsrTranscribeService {

    private final AsrProviderRouter asrProviderRouter;
    private final AiInvocationGuardService aiInvocationGuardService;

    public AsrTranscribeService(
            AsrProviderRouter asrProviderRouter,
            AiInvocationGuardService aiInvocationGuardService
    ) {
        this.asrProviderRouter = asrProviderRouter;
        this.aiInvocationGuardService = aiInvocationGuardService;
    }

    public AsrResult transcribe(AsrRequest request) {
        AsrProvider provider = asrProviderRouter.activeProvider();
        return aiInvocationGuardService.executeWithGuard(
                AiCallType.ASR,
                provider.providerName(),
                buildRequestFingerprint(request),
                () -> provider.transcribe(request)
        );
    }

    private String buildRequestFingerprint(AsrRequest request) {
        if (request == null) {
            return "none";
        }
        String payload = normalize(request.fileUrl())
                + "|" + normalize(request.language())
                + "|" + normalize(request.mimeType());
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

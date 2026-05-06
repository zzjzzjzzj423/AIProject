package com.aimeeting.platform.ai.provider;

import com.aimeeting.platform.ai.config.LlmProperties;
import com.aimeeting.platform.ai.domain.LlmRequest;
import com.aimeeting.platform.ai.domain.LlmResult;
import com.aimeeting.platform.common.exception.BusinessException;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

@Component
public class LlmProviderRouter {

    private final Map<String, LlmProvider> providerMap;
    private final LlmProperties llmProperties;

    public LlmProviderRouter(List<LlmProvider> providers, LlmProperties llmProperties) {
        this.providerMap = providers.stream()
                .collect(Collectors.toMap(
                        p -> p.providerName().toLowerCase(Locale.ROOT),
                        Function.identity()
                ));
        this.llmProperties = llmProperties;
    }

    public LlmProvider activeProvider() {
        String providerName = llmProperties.getActiveProvider().toLowerCase(Locale.ROOT);
        LlmProvider provider = providerMap.get(providerName);
        if (provider == null) {
            throw new BusinessException(
                    "LLM_PROVIDER_NOT_FOUND",
                    "No LLM provider found for: " + llmProperties.getActiveProvider()
            );
        }
        return provider;
    }

    public LlmResult analyze(LlmRequest request) {
        return activeProvider().analyze(request);
    }
}

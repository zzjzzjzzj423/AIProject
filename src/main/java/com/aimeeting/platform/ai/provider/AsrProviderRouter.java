package com.aimeeting.platform.ai.provider;

import com.aimeeting.platform.ai.config.AsrProperties;
import com.aimeeting.platform.ai.domain.AsrRequest;
import com.aimeeting.platform.ai.domain.AsrResult;
import com.aimeeting.platform.common.exception.BusinessException;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

@Component
public class AsrProviderRouter {

    private final Map<String, AsrProvider> providerMap;
    private final AsrProperties asrProperties;

    public AsrProviderRouter(List<AsrProvider> providers, AsrProperties asrProperties) {
        this.providerMap = providers.stream()
                .collect(Collectors.toMap(
                        p -> p.providerName().toLowerCase(Locale.ROOT),
                        Function.identity()
                ));
        this.asrProperties = asrProperties;
    }

    public AsrProvider activeProvider() {
        String providerName = asrProperties.getActiveProvider().toLowerCase(Locale.ROOT);
        AsrProvider provider = providerMap.get(providerName);
        if (provider == null) {
            throw new BusinessException("ASR_PROVIDER_NOT_FOUND", "No ASR provider found for: " + asrProperties.getActiveProvider());
        }
        return provider;
    }

    public AsrResult transcribe(AsrRequest request) {
        return activeProvider().transcribe(request);
    }
}

package com.aimeeting.platform.ai.provider;

import com.aimeeting.platform.ai.domain.LlmRequest;
import com.aimeeting.platform.ai.domain.LlmResult;

public interface LlmProvider {

    String providerName();

    LlmResult analyze(LlmRequest request);
}

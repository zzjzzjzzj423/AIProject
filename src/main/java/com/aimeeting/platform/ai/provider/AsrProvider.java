package com.aimeeting.platform.ai.provider;

import com.aimeeting.platform.ai.domain.AsrRequest;
import com.aimeeting.platform.ai.domain.AsrResult;

public interface AsrProvider {

    String providerName();

    AsrResult transcribe(AsrRequest request);
}

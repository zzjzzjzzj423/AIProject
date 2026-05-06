package com.aimeeting.platform.ai.provider.mock;

import com.aimeeting.platform.ai.domain.AsrRequest;
import com.aimeeting.platform.ai.domain.AsrResult;
import com.aimeeting.platform.ai.provider.AsrProvider;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

@Component
public class MockAsrProvider implements AsrProvider {

    @Override
    public String providerName() {
        return "mock";
    }

    @Override
    public AsrResult transcribe(AsrRequest request) {
        String transcript = "Customer mentioned budget is around 200k, requested delivery in two months, and asked for proposal next week.";
        List<AsrResult.Segment> segments = new ArrayList<>();
        segments.add(new AsrResult.Segment(0, 0, 15000, "Customer mentioned budget is around 200k."));
        segments.add(new AsrResult.Segment(1, 15000, 30000, "Customer requested delivery in two months."));
        segments.add(new AsrResult.Segment(2, 30000, 45000, "Customer asked for proposal next week."));
        return new AsrResult(
                "mock",
                transcript,
                request.language() == null ? "en" : request.language(),
                45,
                segments,
                "{\"provider\":\"mock\"}"
        );
    }
}

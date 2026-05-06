package com.aimeeting.platform.modules.analysis.service;

import com.aimeeting.platform.modules.analysis.dto.AnalysisResponse;
import com.aimeeting.platform.modules.analysis.dto.AnalysisRevisionResponse;
import com.aimeeting.platform.modules.analysis.dto.CreateAnalysisRevisionRequest;

public interface AnalysisService {

    AnalysisResponse getLatestByMeetingId(Long meetingId);

    AnalysisRevisionResponse revise(Long analysisId, CreateAnalysisRevisionRequest request);
}

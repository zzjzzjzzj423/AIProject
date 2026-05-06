package com.aimeeting.platform.modules.analysis.service.impl;

import com.aimeeting.platform.common.BizConstants;
import com.aimeeting.platform.common.exception.BusinessException;
import com.aimeeting.platform.modules.analysis.dto.AnalysisEvidenceResponse;
import com.aimeeting.platform.modules.analysis.dto.AnalysisResponse;
import com.aimeeting.platform.modules.analysis.dto.AnalysisRevisionResponse;
import com.aimeeting.platform.modules.analysis.dto.CreateAnalysisRevisionRequest;
import com.aimeeting.platform.modules.analysis.entity.Analysis;
import com.aimeeting.platform.modules.analysis.entity.AnalysisEvidence;
import com.aimeeting.platform.modules.analysis.entity.AnalysisRevision;
import com.aimeeting.platform.modules.analysis.mapper.AnalysisEvidenceMapper;
import com.aimeeting.platform.modules.analysis.mapper.AnalysisMapper;
import com.aimeeting.platform.modules.analysis.mapper.AnalysisRevisionMapper;
import com.aimeeting.platform.modules.analysis.service.AnalysisService;
import com.aimeeting.platform.modules.meeting.entity.Meeting;
import com.aimeeting.platform.modules.meeting.mapper.MeetingMapper;
import com.aimeeting.platform.security.service.DataPermissionService;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
public class AnalysisServiceImpl implements AnalysisService {

    private final AnalysisMapper analysisMapper;
    private final AnalysisEvidenceMapper analysisEvidenceMapper;
    private final AnalysisRevisionMapper analysisRevisionMapper;
    private final MeetingMapper meetingMapper;
    private final DataPermissionService dataPermissionService;

    public AnalysisServiceImpl(
            AnalysisMapper analysisMapper,
            AnalysisEvidenceMapper analysisEvidenceMapper,
            AnalysisRevisionMapper analysisRevisionMapper,
            MeetingMapper meetingMapper,
            DataPermissionService dataPermissionService
    ) {
        this.analysisMapper = analysisMapper;
        this.analysisEvidenceMapper = analysisEvidenceMapper;
        this.analysisRevisionMapper = analysisRevisionMapper;
        this.meetingMapper = meetingMapper;
        this.dataPermissionService = dataPermissionService;
    }

    @Override
    public AnalysisResponse getLatestByMeetingId(Long meetingId) {
        dataPermissionService.requireMeetingAccess(meetingId);
        Analysis analysis = analysisMapper.selectOne(
                new LambdaQueryWrapper<Analysis>()
                        .eq(Analysis::getMeetingId, meetingId)
                        .orderByDesc(Analysis::getId)
                        .last("LIMIT 1")
        );
        if (analysis == null) {
            throw new BusinessException("ANALYSIS_NOT_FOUND", "Analysis not found for meeting: " + meetingId);
        }
        return toResponse(analysis);
    }

    @Override
    @Transactional
    public AnalysisRevisionResponse revise(Long analysisId, CreateAnalysisRevisionRequest request) {
        Analysis analysis = dataPermissionService.requireAnalysisAccess(analysisId);
        Long revisedBy = resolveRevisedBy(request.revisedBy());

        AnalysisRevision revision = new AnalysisRevision();
        revision.setAnalysisId(analysis.getId());
        revision.setMeetingId(analysis.getMeetingId());
        revision.setRevisedSummary(request.revisedSummary());
        revision.setRevisedActionItems(request.revisedActionItems());
        revision.setRevisedIntentionLevel(request.revisedIntentionLevel());
        revision.setRevisedRiskTags(request.revisedRiskTags());
        revision.setRevisedBy(revisedBy);
        revision.setRevisionReason(request.revisionReason());
        analysisRevisionMapper.insert(revision);

        Meeting meeting = meetingMapper.selectById(analysis.getMeetingId());
        if (meeting != null) {
            if (request.revisedIntentionLevel() != null) {
                meeting.setIntentionLevel(request.revisedIntentionLevel());
            }
            if (BizConstants.MeetingStatus.ANALYSIS_COMPLETED.equals(meeting.getStatus())) {
                meeting.setStatus(BizConstants.MeetingStatus.CONFIRMED);
            }
            meetingMapper.updateById(meeting);
        }

        AnalysisRevision saved = analysisRevisionMapper.selectById(revision.getId());
        return new AnalysisRevisionResponse(
                saved.getId(),
                saved.getAnalysisId(),
                saved.getMeetingId(),
                saved.getRevisedSummary(),
                saved.getRevisedActionItems(),
                saved.getRevisedIntentionLevel(),
                saved.getRevisedRiskTags(),
                saved.getRevisedBy(),
                saved.getRevisionReason(),
                saved.getCreatedAt()
        );
    }

    private Long resolveRevisedBy(Long revisedBy) {
        return dataPermissionService.resolveActingUserId(
                revisedBy,
                "ANALYSIS_REVISE_DENIED",
                "SALES can only revise as current user"
        );
    }

    private AnalysisResponse toResponse(Analysis analysis) {
        List<AnalysisEvidenceResponse> evidence = analysisEvidenceMapper.selectList(
                        new LambdaQueryWrapper<AnalysisEvidence>()
                                .eq(AnalysisEvidence::getAnalysisId, analysis.getId())
                                .orderByAsc(AnalysisEvidence::getId)
                ).stream()
                .map(e -> new AnalysisEvidenceResponse(
                        e.getId(),
                        e.getFieldName(),
                        e.getEvidenceText(),
                        e.getTranscriptSegmentId(),
                        e.getStartTimeMs(),
                        e.getEndTimeMs()
                ))
                .toList();
        return new AnalysisResponse(
                analysis.getId(),
                analysis.getMeetingId(),
                analysis.getTranscriptId(),
                analysis.getSummary(),
                analysis.getCustomerNeeds(),
                analysis.getActionItems(),
                analysis.getIntentionLevel(),
                analysis.getRiskTags(),
                analysis.getSuggestions(),
                analysis.getRawOutput(),
                analysis.getSchemaVersion(),
                analysis.getStatus(),
                analysis.getCreatedAt(),
                evidence
        );
    }
}

package com.aimeeting.platform.modules.transcript.service.impl;

import com.aimeeting.platform.common.exception.BusinessException;
import com.aimeeting.platform.modules.transcript.dto.TranscriptResponse;
import com.aimeeting.platform.modules.transcript.dto.TranscriptSegmentResponse;
import com.aimeeting.platform.modules.transcript.entity.Transcript;
import com.aimeeting.platform.modules.transcript.entity.TranscriptSegment;
import com.aimeeting.platform.modules.transcript.mapper.TranscriptMapper;
import com.aimeeting.platform.modules.transcript.mapper.TranscriptSegmentMapper;
import com.aimeeting.platform.modules.transcript.service.TranscriptService;
import com.aimeeting.platform.security.service.DataPermissionService;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
public class TranscriptServiceImpl implements TranscriptService {

    private final TranscriptMapper transcriptMapper;
    private final TranscriptSegmentMapper transcriptSegmentMapper;
    private final DataPermissionService dataPermissionService;

    public TranscriptServiceImpl(
            TranscriptMapper transcriptMapper,
            TranscriptSegmentMapper transcriptSegmentMapper,
            DataPermissionService dataPermissionService
    ) {
        this.transcriptMapper = transcriptMapper;
        this.transcriptSegmentMapper = transcriptSegmentMapper;
        this.dataPermissionService = dataPermissionService;
    }

    @Override
    public TranscriptResponse getByMeetingId(Long meetingId) {
        dataPermissionService.requireMeetingAccess(meetingId);
        Transcript transcript = transcriptMapper.selectOne(
                new LambdaQueryWrapper<Transcript>()
                        .eq(Transcript::getMeetingId, meetingId)
                        .orderByDesc(Transcript::getId)
                        .last("LIMIT 1")
        );
        if (transcript == null) {
            throw new BusinessException("TRANSCRIPT_NOT_FOUND", "Transcript not found for meeting: " + meetingId);
        }

        List<TranscriptSegmentResponse> segments = transcriptSegmentMapper.selectList(
                        new LambdaQueryWrapper<TranscriptSegment>()
                                .eq(TranscriptSegment::getTranscriptId, transcript.getId())
                                .orderByAsc(TranscriptSegment::getSegmentIndex)
                ).stream()
                .map(s -> new TranscriptSegmentResponse(
                        s.getId(),
                        s.getSegmentIndex(),
                        s.getStartTimeMs(),
                        s.getEndTimeMs(),
                        s.getText()
                ))
                .toList();

        return new TranscriptResponse(
                transcript.getId(),
                transcript.getMeetingId(),
                transcript.getProvider(),
                transcript.getFullText(),
                transcript.getLanguage(),
                transcript.getDurationSeconds(),
                transcript.getWordCount(),
                transcript.getStatus(),
                transcript.getCreatedAt(),
                segments
        );
    }
}

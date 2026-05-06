package com.aimeeting.platform.modules.analysis.entity;

import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.time.LocalDateTime;

@TableName("analysis_evidence")
public class AnalysisEvidence {

    @TableId
    private Long id;

    @TableField("analysis_id")
    private Long analysisId;

    @TableField("meeting_id")
    private Long meetingId;

    @TableField("field_name")
    private String fieldName;

    @TableField("evidence_text")
    private String evidenceText;

    @TableField("transcript_segment_id")
    private Long transcriptSegmentId;

    @TableField("start_time_ms")
    private Integer startTimeMs;

    @TableField("end_time_ms")
    private Integer endTimeMs;

    @TableField("created_at")
    private LocalDateTime createdAt;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public Long getAnalysisId() {
        return analysisId;
    }

    public void setAnalysisId(Long analysisId) {
        this.analysisId = analysisId;
    }

    public Long getMeetingId() {
        return meetingId;
    }

    public void setMeetingId(Long meetingId) {
        this.meetingId = meetingId;
    }

    public String getFieldName() {
        return fieldName;
    }

    public void setFieldName(String fieldName) {
        this.fieldName = fieldName;
    }

    public String getEvidenceText() {
        return evidenceText;
    }

    public void setEvidenceText(String evidenceText) {
        this.evidenceText = evidenceText;
    }

    public Long getTranscriptSegmentId() {
        return transcriptSegmentId;
    }

    public void setTranscriptSegmentId(Long transcriptSegmentId) {
        this.transcriptSegmentId = transcriptSegmentId;
    }

    public Integer getStartTimeMs() {
        return startTimeMs;
    }

    public void setStartTimeMs(Integer startTimeMs) {
        this.startTimeMs = startTimeMs;
    }

    public Integer getEndTimeMs() {
        return endTimeMs;
    }

    public void setEndTimeMs(Integer endTimeMs) {
        this.endTimeMs = endTimeMs;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(LocalDateTime createdAt) {
        this.createdAt = createdAt;
    }
}

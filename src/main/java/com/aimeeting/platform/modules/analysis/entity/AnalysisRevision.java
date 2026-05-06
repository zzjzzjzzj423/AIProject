package com.aimeeting.platform.modules.analysis.entity;

import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.time.LocalDateTime;

@TableName("analysis_revision")
public class AnalysisRevision {

    @TableId
    private Long id;

    @TableField("analysis_id")
    private Long analysisId;

    @TableField("meeting_id")
    private Long meetingId;

    @TableField("revised_summary")
    private String revisedSummary;

    @TableField("revised_action_items")
    private String revisedActionItems;

    @TableField("revised_intention_level")
    private String revisedIntentionLevel;

    @TableField("revised_risk_tags")
    private String revisedRiskTags;

    @TableField("revised_by")
    private Long revisedBy;

    @TableField("revision_reason")
    private String revisionReason;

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

    public String getRevisedSummary() {
        return revisedSummary;
    }

    public void setRevisedSummary(String revisedSummary) {
        this.revisedSummary = revisedSummary;
    }

    public String getRevisedActionItems() {
        return revisedActionItems;
    }

    public void setRevisedActionItems(String revisedActionItems) {
        this.revisedActionItems = revisedActionItems;
    }

    public String getRevisedIntentionLevel() {
        return revisedIntentionLevel;
    }

    public void setRevisedIntentionLevel(String revisedIntentionLevel) {
        this.revisedIntentionLevel = revisedIntentionLevel;
    }

    public String getRevisedRiskTags() {
        return revisedRiskTags;
    }

    public void setRevisedRiskTags(String revisedRiskTags) {
        this.revisedRiskTags = revisedRiskTags;
    }

    public Long getRevisedBy() {
        return revisedBy;
    }

    public void setRevisedBy(Long revisedBy) {
        this.revisedBy = revisedBy;
    }

    public String getRevisionReason() {
        return revisionReason;
    }

    public void setRevisionReason(String revisionReason) {
        this.revisionReason = revisionReason;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(LocalDateTime createdAt) {
        this.createdAt = createdAt;
    }
}

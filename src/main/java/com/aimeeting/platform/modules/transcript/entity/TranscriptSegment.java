package com.aimeeting.platform.modules.transcript.entity;

import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.time.LocalDateTime;

@TableName("transcript_segment")
public class TranscriptSegment {

    @TableId
    private Long id;

    @TableField("transcript_id")
    private Long transcriptId;

    @TableField("meeting_id")
    private Long meetingId;

    @TableField("start_time_ms")
    private Integer startTimeMs;

    @TableField("end_time_ms")
    private Integer endTimeMs;

    @TableField("text")
    private String text;

    @TableField("segment_index")
    private Integer segmentIndex;

    @TableField("created_at")
    private LocalDateTime createdAt;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public Long getTranscriptId() {
        return transcriptId;
    }

    public void setTranscriptId(Long transcriptId) {
        this.transcriptId = transcriptId;
    }

    public Long getMeetingId() {
        return meetingId;
    }

    public void setMeetingId(Long meetingId) {
        this.meetingId = meetingId;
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

    public String getText() {
        return text;
    }

    public void setText(String text) {
        this.text = text;
    }

    public Integer getSegmentIndex() {
        return segmentIndex;
    }

    public void setSegmentIndex(Integer segmentIndex) {
        this.segmentIndex = segmentIndex;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(LocalDateTime createdAt) {
        this.createdAt = createdAt;
    }
}

package com.aimeeting.platform.modules.crm.service.impl;

import com.aimeeting.platform.common.BizConstants;
import com.aimeeting.platform.common.exception.BusinessException;
import com.aimeeting.platform.modules.analysis.entity.Analysis;
import com.aimeeting.platform.modules.analysis.mapper.AnalysisMapper;
import com.aimeeting.platform.modules.crm.dto.CrmSyncRecordResponse;
import com.aimeeting.platform.modules.crm.entity.CrmSyncLog;
import com.aimeeting.platform.modules.crm.entity.CrmSyncRecord;
import com.aimeeting.platform.modules.crm.entity.MockCrmCustomer;
import com.aimeeting.platform.modules.crm.entity.MockCrmFollowRecord;
import com.aimeeting.platform.modules.crm.entity.MockCrmOpportunity;
import com.aimeeting.platform.modules.crm.entity.MockCrmTask;
import com.aimeeting.platform.modules.crm.mapper.CrmSyncLogMapper;
import com.aimeeting.platform.modules.crm.mapper.CrmSyncRecordMapper;
import com.aimeeting.platform.modules.crm.mapper.MockCrmCustomerMapper;
import com.aimeeting.platform.modules.crm.mapper.MockCrmFollowRecordMapper;
import com.aimeeting.platform.modules.crm.mapper.MockCrmOpportunityMapper;
import com.aimeeting.platform.modules.crm.mapper.MockCrmTaskMapper;
import com.aimeeting.platform.modules.crm.service.CrmSyncService;
import com.aimeeting.platform.modules.meeting.entity.Meeting;
import com.aimeeting.platform.modules.meeting.mapper.MeetingMapper;
import com.aimeeting.platform.security.service.DataPermissionService;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

@Service
public class CrmSyncServiceImpl implements CrmSyncService {

    private final CrmSyncRecordMapper crmSyncRecordMapper;
    private final CrmSyncLogMapper crmSyncLogMapper;
    private final MockCrmCustomerMapper mockCrmCustomerMapper;
    private final MockCrmOpportunityMapper mockCrmOpportunityMapper;
    private final MockCrmFollowRecordMapper mockCrmFollowRecordMapper;
    private final MockCrmTaskMapper mockCrmTaskMapper;
    private final MeetingMapper meetingMapper;
    private final AnalysisMapper analysisMapper;
    private final ObjectMapper objectMapper;
    private final DataPermissionService dataPermissionService;

    public CrmSyncServiceImpl(
            CrmSyncRecordMapper crmSyncRecordMapper,
            CrmSyncLogMapper crmSyncLogMapper,
            MockCrmCustomerMapper mockCrmCustomerMapper,
            MockCrmOpportunityMapper mockCrmOpportunityMapper,
            MockCrmFollowRecordMapper mockCrmFollowRecordMapper,
            MockCrmTaskMapper mockCrmTaskMapper,
            MeetingMapper meetingMapper,
            AnalysisMapper analysisMapper,
            ObjectMapper objectMapper,
            DataPermissionService dataPermissionService
    ) {
        this.crmSyncRecordMapper = crmSyncRecordMapper;
        this.crmSyncLogMapper = crmSyncLogMapper;
        this.mockCrmCustomerMapper = mockCrmCustomerMapper;
        this.mockCrmOpportunityMapper = mockCrmOpportunityMapper;
        this.mockCrmFollowRecordMapper = mockCrmFollowRecordMapper;
        this.mockCrmTaskMapper = mockCrmTaskMapper;
        this.meetingMapper = meetingMapper;
        this.analysisMapper = analysisMapper;
        this.objectMapper = objectMapper;
        this.dataPermissionService = dataPermissionService;
    }

    @Override
    public CrmSyncRecord executeSync(Long meetingId) {
        Meeting meeting = meetingMapper.selectById(meetingId);
        if (meeting == null) {
            throw new BusinessException("MEETING_NOT_FOUND", "Meeting not found: " + meetingId);
        }
        if (!BizConstants.MeetingStatus.ANALYSIS_COMPLETED.equals(meeting.getStatus())
                && !BizConstants.MeetingStatus.CONFIRMED.equals(meeting.getStatus())) {
            throw new BusinessException("CRM_SYNC_NOT_ALLOWED", "CRM sync only allowed in ANALYSIS_COMPLETED or CONFIRMED");
        }

        Analysis analysis = analysisMapper.selectOne(
                new LambdaQueryWrapper<Analysis>()
                        .eq(Analysis::getMeetingId, meetingId)
                        .eq(Analysis::getStatus, "SUCCESS")
                        .orderByDesc(Analysis::getId)
                        .last("LIMIT 1")
        );
        if (analysis == null) {
            throw new BusinessException("ANALYSIS_NOT_FOUND", "No successful analysis found for meeting: " + meetingId);
        }

        CrmSyncRecord syncRecord = findOrCreateRecord(meetingId, analysis.getId());
        try {
            moveSyncRecordToSyncing(syncRecord);
            moveMeetingToSyncing(meeting);

            MockCrmCustomer customer = findOrCreateCustomer(meeting);
            MockCrmOpportunity opportunity = findOrCreateOpportunity(meeting, analysis, customer);
            insertFollowRecord(meeting, opportunity, customer, analysis);
            rebuildTasks(meeting, opportunity, customer, analysis.getActionItems());

            syncRecord.setSyncStatus("SUCCESS");
            syncRecord.setErrorCode(null);
            syncRecord.setErrorMessage(null);
            syncRecord.setRetryable(Boolean.TRUE);
            syncRecord.setTargetCustomerId(String.valueOf(customer.getId()));
            syncRecord.setTargetOpportunityId(String.valueOf(opportunity.getId()));
            crmSyncRecordMapper.updateById(syncRecord);

            insertLog(syncRecord.getId(), meeting.getId(), "SUCCESS", analysis.getActionItems(), "{\"status\":\"ok\"}", null);

            Meeting updateMeeting = new Meeting();
            updateMeeting.setId(meeting.getId());
            updateMeeting.setCrmSyncStatus(BizConstants.CrmSyncStatus.SYNC_SUCCESS);
            if (BizConstants.MeetingStatus.CONFIRMED.equals(meeting.getStatus())) {
                updateMeeting.setStatus(BizConstants.MeetingStatus.CRM_SYNCED);
            }
            meetingMapper.updateById(updateMeeting);
            return crmSyncRecordMapper.selectById(syncRecord.getId());
        } catch (Exception ex) {
            CrmSyncRecord failUpdate = new CrmSyncRecord();
            failUpdate.setId(syncRecord.getId());
            failUpdate.setSyncStatus("FAILED");
            failUpdate.setErrorCode("CRM_SYNC_FAILED");
            failUpdate.setErrorMessage(ex.getMessage());
            failUpdate.setRetryable(Boolean.TRUE);
            crmSyncRecordMapper.updateById(failUpdate);

            Meeting meetingFail = new Meeting();
            meetingFail.setId(meeting.getId());
            meetingFail.setCrmSyncStatus(BizConstants.CrmSyncStatus.SYNC_FAILED);
            meetingMapper.updateById(meetingFail);

            insertLog(syncRecord.getId(), meeting.getId(), "FAILED", null, null, ex.getMessage());
            throw new BusinessException("CRM_SYNC_FAILED", ex.getMessage());
        }
    }

    @Override
    public CrmSyncRecordResponse getLatestByMeetingId(Long meetingId) {
        dataPermissionService.requireMeetingAccess(meetingId);
        CrmSyncRecord record = crmSyncRecordMapper.selectOne(
                new LambdaQueryWrapper<CrmSyncRecord>()
                        .eq(CrmSyncRecord::getMeetingId, meetingId)
                        .orderByDesc(CrmSyncRecord::getId)
                        .last("LIMIT 1")
        );
        if (record == null) {
            throw new BusinessException("CRM_SYNC_RECORD_NOT_FOUND", "CRM sync record not found for meeting: " + meetingId);
        }
        return toResponse(record);
    }

    @Override
    public List<CrmSyncRecordResponse> listByMeetingId(Long meetingId) {
        dataPermissionService.requireMeetingAccess(meetingId);
        return crmSyncRecordMapper.selectList(
                        new LambdaQueryWrapper<CrmSyncRecord>()
                                .eq(CrmSyncRecord::getMeetingId, meetingId)
                                .orderByDesc(CrmSyncRecord::getId)
                ).stream()
                .map(this::toResponse)
                .toList();
    }

    private CrmSyncRecord findOrCreateRecord(Long meetingId, Long analysisId) {
        CrmSyncRecord existing = crmSyncRecordMapper.selectOne(
                new LambdaQueryWrapper<CrmSyncRecord>()
                        .eq(CrmSyncRecord::getMeetingId, meetingId)
                        .eq(CrmSyncRecord::getAnalysisId, analysisId)
                        .eq(CrmSyncRecord::getCrmType, "MOCK_CRM")
                        .orderByDesc(CrmSyncRecord::getId)
                        .last("LIMIT 1")
        );
        if (existing != null) {
            return existing;
        }

        CrmSyncRecord record = new CrmSyncRecord();
        record.setMeetingId(meetingId);
        record.setAnalysisId(analysisId);
        record.setCrmType("MOCK_CRM");
        record.setSyncStatus("PENDING");
        record.setRetryCount(0);
        record.setMaxRetryCount(3);
        record.setRetryable(Boolean.TRUE);
        crmSyncRecordMapper.insert(record);
        return crmSyncRecordMapper.selectById(record.getId());
    }

    private void moveSyncRecordToSyncing(CrmSyncRecord syncRecord) {
        if ("SUCCESS".equals(syncRecord.getSyncStatus())) {
            return;
        }
        if ("FAILED".equals(syncRecord.getSyncStatus()) || "RETRYING".equals(syncRecord.getSyncStatus())) {
            syncRecord.setSyncStatus("SYNCING");
            crmSyncRecordMapper.updateById(syncRecord);
            return;
        }
        if ("PENDING".equals(syncRecord.getSyncStatus())) {
            syncRecord.setSyncStatus("SYNCING");
            crmSyncRecordMapper.updateById(syncRecord);
            return;
        }
        throw new BusinessException("CRM_SYNC_INVALID_STATE", "Cannot sync from state: " + syncRecord.getSyncStatus());
    }

    private void moveMeetingToSyncing(Meeting meeting) {
        if (BizConstants.CrmSyncStatus.NOT_SYNCED.equals(meeting.getCrmSyncStatus())
                || BizConstants.CrmSyncStatus.SYNC_FAILED.equals(meeting.getCrmSyncStatus())
                || BizConstants.CrmSyncStatus.RETRYING.equals(meeting.getCrmSyncStatus())) {
            Meeting update = new Meeting();
            update.setId(meeting.getId());
            if (BizConstants.CrmSyncStatus.SYNC_FAILED.equals(meeting.getCrmSyncStatus())) {
                update.setCrmSyncStatus(BizConstants.CrmSyncStatus.RETRYING);
                meetingMapper.updateById(update);
            }
            update.setCrmSyncStatus(BizConstants.CrmSyncStatus.SYNCING);
            meetingMapper.updateById(update);
        }
    }

    private MockCrmCustomer findOrCreateCustomer(Meeting meeting) {
        MockCrmCustomer customer = mockCrmCustomerMapper.selectOne(
                new LambdaQueryWrapper<MockCrmCustomer>()
                        .eq(MockCrmCustomer::getCustomerName, meeting.getCustomerName())
                        .eq(MockCrmCustomer::getOwnerUserId, meeting.getSalesUserId())
                        .last("LIMIT 1")
        );
        if (customer != null) {
            return customer;
        }

        MockCrmCustomer create = new MockCrmCustomer();
        create.setCustomerName(meeting.getCustomerName());
        create.setOwnerUserId(meeting.getSalesUserId());
        create.setSourceMeetingId(meeting.getId());
        mockCrmCustomerMapper.insert(create);
        return mockCrmCustomerMapper.selectById(create.getId());
    }

    private MockCrmOpportunity findOrCreateOpportunity(Meeting meeting, Analysis analysis, MockCrmCustomer customer) {
        MockCrmOpportunity opp = mockCrmOpportunityMapper.selectOne(
                new LambdaQueryWrapper<MockCrmOpportunity>()
                        .eq(MockCrmOpportunity::getMeetingId, meeting.getId())
                        .last("LIMIT 1")
        );
        if (opp == null) {
            opp = new MockCrmOpportunity();
            opp.setCustomerId(customer.getId());
            opp.setMeetingId(meeting.getId());
            opp.setOpportunityName(meeting.getCustomerName() + " Opportunity");
            opp.setIntentionLevel(analysis.getIntentionLevel());
            opp.setRiskTags(analysis.getRiskTags());
            opp.setSummary(analysis.getSummary());
            opp.setDetailLink("/meetings/" + meeting.getId());
            mockCrmOpportunityMapper.insert(opp);
            return mockCrmOpportunityMapper.selectById(opp.getId());
        }

        opp.setCustomerId(customer.getId());
        opp.setIntentionLevel(analysis.getIntentionLevel());
        opp.setRiskTags(analysis.getRiskTags());
        opp.setSummary(analysis.getSummary());
        opp.setDetailLink("/meetings/" + meeting.getId());
        mockCrmOpportunityMapper.updateById(opp);
        return mockCrmOpportunityMapper.selectById(opp.getId());
    }

    private void insertFollowRecord(Meeting meeting, MockCrmOpportunity opportunity, MockCrmCustomer customer, Analysis analysis) {
        MockCrmFollowRecord followRecord = new MockCrmFollowRecord();
        followRecord.setCustomerId(customer.getId());
        followRecord.setOpportunityId(opportunity.getId());
        followRecord.setMeetingId(meeting.getId());
        followRecord.setCreatedBy(meeting.getSalesUserId());
        followRecord.setContent(analysis.getSummary());
        mockCrmFollowRecordMapper.insert(followRecord);
    }

    private void rebuildTasks(Meeting meeting, MockCrmOpportunity opportunity, MockCrmCustomer customer, String actionItemsJson) {
        mockCrmTaskMapper.delete(new LambdaQueryWrapper<MockCrmTask>()
                .eq(MockCrmTask::getMeetingId, meeting.getId()));

        List<MockCrmTask> tasks = parseTasks(meeting, opportunity, customer, actionItemsJson);
        for (MockCrmTask task : tasks) {
            mockCrmTaskMapper.insert(task);
        }
    }

    private List<MockCrmTask> parseTasks(
            Meeting meeting,
            MockCrmOpportunity opportunity,
            MockCrmCustomer customer,
            String actionItemsJson
    ) {
        List<MockCrmTask> tasks = new ArrayList<>();
        if (actionItemsJson == null || actionItemsJson.isBlank()) {
            tasks.add(defaultTask(meeting, opportunity, customer, "Follow up with customer"));
            return tasks;
        }

        try {
            JsonNode root = objectMapper.readTree(actionItemsJson);
            if (!root.isArray() || root.isEmpty()) {
                tasks.add(defaultTask(meeting, opportunity, customer, "Follow up with customer"));
                return tasks;
            }
            for (JsonNode item : root) {
                String content = item.path("content").asText("Follow up with customer");
                String owner = item.path("owner").asText("sales");
                String deadlineText = item.path("deadline").asText(null);
                LocalDate deadline = null;
                if (deadlineText != null && !deadlineText.isBlank()) {
                    deadline = LocalDate.parse(deadlineText);
                }
                MockCrmTask task = new MockCrmTask();
                task.setCustomerId(customer.getId());
                task.setOpportunityId(opportunity.getId());
                task.setMeetingId(meeting.getId());
                task.setContent(content);
                task.setOwner(owner);
                task.setDeadline(deadline);
                task.setStatus("TODO");
                tasks.add(task);
            }
        } catch (Exception ex) {
            tasks.add(defaultTask(meeting, opportunity, customer, "Follow up with customer"));
        }
        return tasks;
    }

    private MockCrmTask defaultTask(Meeting meeting, MockCrmOpportunity opportunity, MockCrmCustomer customer, String content) {
        MockCrmTask task = new MockCrmTask();
        task.setCustomerId(customer.getId());
        task.setOpportunityId(opportunity.getId());
        task.setMeetingId(meeting.getId());
        task.setContent(content);
        task.setOwner("sales");
        task.setStatus("TODO");
        return task;
    }

    private void insertLog(
            Long syncRecordId,
            Long meetingId,
            String status,
            String requestPayload,
            String responsePayload,
            String errorMessage
    ) {
        CrmSyncLog log = new CrmSyncLog();
        log.setSyncRecordId(syncRecordId);
        log.setMeetingId(meetingId);
        log.setStatus(status);
        log.setRequestPayload(requestPayload);
        log.setResponsePayload(responsePayload);
        log.setErrorMessage(errorMessage);
        crmSyncLogMapper.insert(log);
    }

    private CrmSyncRecordResponse toResponse(CrmSyncRecord record) {
        return new CrmSyncRecordResponse(
                record.getId(),
                record.getMeetingId(),
                record.getAnalysisId(),
                record.getCrmType(),
                record.getSyncStatus(),
                record.getRetryCount(),
                record.getMaxRetryCount(),
                record.getTargetCustomerId(),
                record.getTargetOpportunityId(),
                record.getErrorCode(),
                record.getErrorMessage(),
                record.getRetryable(),
                record.getLastSyncAt(),
                record.getCreatedAt(),
                record.getUpdatedAt()
        );
    }
}

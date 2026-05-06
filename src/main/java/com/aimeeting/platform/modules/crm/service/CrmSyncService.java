package com.aimeeting.platform.modules.crm.service;

import com.aimeeting.platform.modules.crm.dto.CrmSyncRecordResponse;
import com.aimeeting.platform.modules.crm.entity.CrmSyncRecord;

import java.util.List;

public interface CrmSyncService {

    CrmSyncRecord executeSync(Long meetingId);

    CrmSyncRecordResponse getLatestByMeetingId(Long meetingId);

    List<CrmSyncRecordResponse> listByMeetingId(Long meetingId);
}

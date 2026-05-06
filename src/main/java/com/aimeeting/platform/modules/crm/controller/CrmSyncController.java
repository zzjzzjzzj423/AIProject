package com.aimeeting.platform.modules.crm.controller;

import com.aimeeting.platform.modules.crm.dto.CrmSyncRecordResponse;
import com.aimeeting.platform.modules.crm.service.CrmSyncService;
import jakarta.validation.constraints.NotNull;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@Validated
@RestController
@RequestMapping("/api/v1/meetings/{meetingId}/crm-sync")
public class CrmSyncController {

    private final CrmSyncService crmSyncService;

    public CrmSyncController(CrmSyncService crmSyncService) {
        this.crmSyncService = crmSyncService;
    }

    @GetMapping("/latest")
    public CrmSyncRecordResponse latest(@PathVariable @NotNull Long meetingId) {
        return crmSyncService.getLatestByMeetingId(meetingId);
    }

    @GetMapping("/records")
    public List<CrmSyncRecordResponse> records(@PathVariable @NotNull Long meetingId) {
        return crmSyncService.listByMeetingId(meetingId);
    }
}

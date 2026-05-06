package com.aimeeting.platform.modules.file.controller;

import com.aimeeting.platform.modules.file.dto.CreatePresignedUploadRequest;
import com.aimeeting.platform.modules.file.dto.MeetingFileResponse;
import com.aimeeting.platform.modules.file.dto.PresignedUploadResponse;
import com.aimeeting.platform.modules.file.dto.UploadMeetingFileRequest;
import com.aimeeting.platform.modules.file.service.MeetingFileService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import org.springframework.http.MediaType;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;

@Validated
@RestController
@RequestMapping("/api/v1/meetings/{meetingId}/files")
public class MeetingFileController {

    private final MeetingFileService meetingFileService;

    public MeetingFileController(MeetingFileService meetingFileService) {
        this.meetingFileService = meetingFileService;
    }

    @PostMapping
    public MeetingFileResponse upload(
            @PathVariable @NotNull Long meetingId,
            @Valid @RequestBody UploadMeetingFileRequest request
    ) {
        return meetingFileService.upload(meetingId, request);
    }

    @PostMapping(value = "/multipart", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public MeetingFileResponse uploadMultipart(
            @PathVariable @NotNull Long meetingId,
            @RequestParam("file") MultipartFile file,
            @RequestParam(value = "fileType", required = false) String fileType,
            @RequestParam(value = "uploadedBy", required = false) Long uploadedBy,
            @RequestParam(value = "durationSeconds", required = false) Integer durationSeconds
    ) {
        return meetingFileService.uploadMultipart(meetingId, fileType, file, uploadedBy, durationSeconds);
    }

    @PostMapping("/presigned-upload")
    public PresignedUploadResponse createPresignedUpload(
            @PathVariable @NotNull Long meetingId,
            @Valid @RequestBody CreatePresignedUploadRequest request
    ) {
        return meetingFileService.createPresignedUpload(meetingId, request);
    }

    @GetMapping
    public List<MeetingFileResponse> list(@PathVariable @NotNull Long meetingId) {
        return meetingFileService.listByMeetingId(meetingId);
    }
}

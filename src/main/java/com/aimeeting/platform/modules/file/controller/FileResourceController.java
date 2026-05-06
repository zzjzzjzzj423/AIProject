package com.aimeeting.platform.modules.file.controller;

import com.aimeeting.platform.modules.file.dto.FileDownloadUrlResponse;
import com.aimeeting.platform.modules.file.service.MeetingFileService;
import jakarta.validation.constraints.NotNull;
import org.springframework.core.io.Resource;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Validated
@RestController
@RequestMapping("/api/v1/files")
public class FileResourceController {

    private final MeetingFileService meetingFileService;

    public FileResourceController(MeetingFileService meetingFileService) {
        this.meetingFileService = meetingFileService;
    }

    @GetMapping("/{fileId}/download")
    public ResponseEntity<Resource> download(@PathVariable @NotNull Long fileId) {
        Resource resource = meetingFileService.download(fileId);
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_OCTET_STREAM);
        headers.setContentDisposition(ContentDisposition.attachment()
                .filename(resource.getFilename() == null ? "file.bin" : resource.getFilename())
                .build());
        return ResponseEntity.ok()
                .headers(headers)
                .body(resource);
    }

    @GetMapping("/{fileId}/download-url")
    public FileDownloadUrlResponse downloadUrl(@PathVariable @NotNull Long fileId) {
        return meetingFileService.createDownloadUrl(fileId);
    }
}

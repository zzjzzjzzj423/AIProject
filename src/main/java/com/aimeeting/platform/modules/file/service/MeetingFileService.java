package com.aimeeting.platform.modules.file.service;

import com.aimeeting.platform.modules.file.dto.CreatePresignedUploadRequest;
import com.aimeeting.platform.modules.file.dto.FileDownloadUrlResponse;
import com.aimeeting.platform.modules.file.dto.MeetingFileResponse;
import com.aimeeting.platform.modules.file.dto.PresignedUploadResponse;
import com.aimeeting.platform.modules.file.dto.UploadMeetingFileRequest;
import org.springframework.core.io.Resource;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;

public interface MeetingFileService {

    MeetingFileResponse upload(Long meetingId, UploadMeetingFileRequest request);

    MeetingFileResponse uploadMultipart(Long meetingId, String fileType, MultipartFile file, Long uploadedBy, Integer durationSeconds);

    PresignedUploadResponse createPresignedUpload(Long meetingId, CreatePresignedUploadRequest request);

    Resource download(Long fileId);

    FileDownloadUrlResponse createDownloadUrl(Long fileId);

    List<MeetingFileResponse> listByMeetingId(Long meetingId);
}

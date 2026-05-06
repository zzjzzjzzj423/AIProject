package com.aimeeting.platform.modules.file.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record UploadMeetingFileRequest(
        @NotBlank @Pattern(regexp = "ORIGINAL_AUDIO|ORIGINAL_VIDEO|EXTRACTED_AUDIO") String fileType,
        @NotBlank @Size(max = 255) String fileName,
        @Size(max = 1024) String fileUrl,
        @Size(max = 1024) String objectKey,
        @NotNull Long fileSize,
        @NotBlank @Size(max = 128) String mimeType,
        Integer durationSeconds,
        @Size(min = 64, max = 64) String fileHash,
        Long uploadedBy
) {
}

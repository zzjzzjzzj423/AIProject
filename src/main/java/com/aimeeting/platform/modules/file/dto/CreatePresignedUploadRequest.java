package com.aimeeting.platform.modules.file.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record CreatePresignedUploadRequest(
        @NotBlank @Size(max = 255) String fileName,
        @NotBlank @Size(max = 128) String mimeType,
        @NotBlank @Pattern(regexp = "^[a-fA-F0-9]{64}$") String fileHash
) {
}

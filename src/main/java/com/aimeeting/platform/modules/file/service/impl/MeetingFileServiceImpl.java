package com.aimeeting.platform.modules.file.service.impl;

import com.aimeeting.platform.common.BizConstants;
import com.aimeeting.platform.common.exception.BusinessException;
import com.aimeeting.platform.modules.file.dto.CreatePresignedUploadRequest;
import com.aimeeting.platform.modules.file.dto.FileDownloadUrlResponse;
import com.aimeeting.platform.modules.file.dto.MeetingFileResponse;
import com.aimeeting.platform.modules.file.dto.PresignedUploadResponse;
import com.aimeeting.platform.modules.file.dto.UploadMeetingFileRequest;
import com.aimeeting.platform.modules.file.entity.MeetingFile;
import com.aimeeting.platform.modules.file.mapper.MeetingFileMapper;
import com.aimeeting.platform.modules.file.service.MeetingFileService;
import com.aimeeting.platform.security.service.DataPermissionService;
import com.aimeeting.platform.storage.config.StorageProperties;
import com.aimeeting.platform.storage.service.LocalFileStorageService;
import com.aimeeting.platform.storage.service.MediaDurationProbeService;
import com.aimeeting.platform.storage.service.MinioStorageService;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.Resource;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

@Service
public class MeetingFileServiceImpl implements MeetingFileService {

    private static final Pattern SHA256_PATTERN = Pattern.compile("^[a-f0-9]{64}$");

    private final MeetingFileMapper meetingFileMapper;
    private final LocalFileStorageService localFileStorageService;
    private final MinioStorageService minioStorageService;
    private final MediaDurationProbeService mediaDurationProbeService;
    private final StorageProperties storageProperties;
    private final DataPermissionService dataPermissionService;

    public MeetingFileServiceImpl(
            MeetingFileMapper meetingFileMapper,
            LocalFileStorageService localFileStorageService,
            MinioStorageService minioStorageService,
            MediaDurationProbeService mediaDurationProbeService,
            StorageProperties storageProperties,
            DataPermissionService dataPermissionService
    ) {
        this.meetingFileMapper = meetingFileMapper;
        this.localFileStorageService = localFileStorageService;
        this.minioStorageService = minioStorageService;
        this.mediaDurationProbeService = mediaDurationProbeService;
        this.storageProperties = storageProperties;
        this.dataPermissionService = dataPermissionService;
    }

    @Override
    public MeetingFileResponse upload(Long meetingId, UploadMeetingFileRequest request) {
        dataPermissionService.requireMeetingAccess(meetingId);
        Long resolvedUploadedBy = resolveUploadedBy(request.uploadedBy());
        String objectKey = null;
        String fileUrl;
        if (useMinioProvider()) {
            objectKey = resolveObjectKey(request.objectKey());
            fileUrl = minioStorageService.toStorageUrlByObjectKey(objectKey);
        } else {
            fileUrl = resolveLocalFileUrl(request.fileUrl());
        }

        String normalizedFileHash = normalizeFileHash(request.fileHash());
        if (useMinioProvider() && !StringUtils.hasText(normalizedFileHash)) {
            throw new BusinessException("FILE_HASH_REQUIRED", "fileHash is required in MinIO mode");
        }
        MeetingFile existing = findByMeetingIdAndFileHash(meetingId, normalizedFileHash);
        if (existing != null) {
            ensureIdempotentRequest(existing, fileUrl);
            return toResponse(existing);
        }

        if (useMinioProvider()) {
            minioStorageService.assertObjectExistsByObjectKey(objectKey);
        }
        if (StringUtils.hasText(normalizedFileHash)) {
            verifyStoredFileHash(fileUrl, normalizedFileHash);
        }

        Integer resolvedDuration = request.durationSeconds();
        if (resolvedDuration == null) {
            resolvedDuration = probeDurationFromStoredFile(
                    fileUrl,
                    request.mimeType(),
                    request.fileName()
            );
        }

        MeetingFile entity = new MeetingFile();
        entity.setMeetingId(meetingId);
        entity.setFileType(request.fileType());
        entity.setFileName(request.fileName().trim());
        entity.setFileUrl(fileUrl);
        entity.setFileSize(request.fileSize());
        entity.setMimeType(request.mimeType().trim());
        entity.setDurationSeconds(resolvedDuration);
        entity.setFileHash(normalizedFileHash);
        entity.setUploadedBy(resolvedUploadedBy);
        entity.setUploadStatus(BizConstants.UploadStatus.UPLOADED);
        try {
            meetingFileMapper.insert(entity);
            return toResponse(meetingFileMapper.selectById(entity.getId()));
        } catch (DuplicateKeyException ex) {
            MeetingFile duplicate = findByMeetingIdAndFileHash(meetingId, normalizedFileHash);
            if (duplicate != null) {
                ensureIdempotentRequest(duplicate, fileUrl);
                return toResponse(duplicate);
            }
            throw new BusinessException("FILE_METADATA_DUPLICATE", "Duplicate file metadata");
        }
    }

    @Override
    public MeetingFileResponse uploadMultipart(Long meetingId, String fileType, MultipartFile file, Long uploadedBy, Integer durationSeconds) {
        dataPermissionService.requireMeetingAccess(meetingId);
        if (file == null || file.isEmpty()) {
            throw new BusinessException("FILE_EMPTY", "Uploaded file is empty");
        }

        String resolvedFileType = StringUtils.hasText(fileType) ? fileType : inferFileType(file.getContentType());
        validateFileType(resolvedFileType);
        String hash = sha256(file);
        MeetingFile existing = findByMeetingIdAndFileHash(meetingId, hash);
        if (existing != null) {
            return toResponse(existing);
        }
        String storedPath = useMinioProvider()
                ? minioStorageService.store(file, hash)
                : localFileStorageService.store(file);
        String originalName = file.getOriginalFilename();
        String mimeType = StringUtils.hasText(file.getContentType()) ? file.getContentType() : "application/octet-stream";
        Integer resolvedDuration = durationSeconds != null
                ? durationSeconds
                : mediaDurationProbeService.probeFromMultipart(file, mimeType, originalName);

        MeetingFile entity = new MeetingFile();
        entity.setMeetingId(meetingId);
        entity.setFileType(resolvedFileType);
        entity.setFileName(StringUtils.hasText(originalName) ? originalName : "upload.bin");
        entity.setFileUrl(storedPath);
        entity.setFileSize(file.getSize());
        entity.setMimeType(mimeType);
        entity.setDurationSeconds(resolvedDuration);
        entity.setFileHash(hash);
        entity.setUploadedBy(resolveUploadedBy(uploadedBy));
        entity.setUploadStatus(BizConstants.UploadStatus.UPLOADED);
        try {
            meetingFileMapper.insert(entity);
            return toResponse(meetingFileMapper.selectById(entity.getId()));
        } catch (DuplicateKeyException ex) {
            MeetingFile duplicate = findByMeetingIdAndFileHash(meetingId, hash);
            if (duplicate != null) {
                return toResponse(duplicate);
            }
            throw new BusinessException("FILE_METADATA_DUPLICATE", "Duplicate file metadata");
        }
    }

    @Override
    public PresignedUploadResponse createPresignedUpload(Long meetingId, CreatePresignedUploadRequest request) {
        dataPermissionService.requireMeetingAccess(meetingId);
        if (!useMinioProvider()) {
            throw new BusinessException("PRESIGN_UPLOAD_UNSUPPORTED", "Presigned upload requires storage.active-provider=minio");
        }
        String normalizedFileHash = normalizeFileHash(request.fileHash());
        if (!StringUtils.hasText(normalizedFileHash)) {
            throw new BusinessException("FILE_HASH_REQUIRED", "fileHash is required");
        }
        MeetingFile existing = findByMeetingIdAndFileHash(meetingId, normalizedFileHash);
        if (existing != null) {
            return new PresignedUploadResponse(
                    true,
                    toResponse(existing),
                    null,
                    null,
                    null,
                    null,
                    null,
                    null
            );
        }

        MinioStorageService.PresignedUploadResult result = minioStorageService.createPresignedUpload(
                request.fileName(),
                request.mimeType(),
                normalizedFileHash,
                storageProperties.getPresignUploadExpire()
        );
        return new PresignedUploadResponse(
                false,
                null,
                result.uploadUrl(),
                result.fileUrl(),
                result.objectKey(),
                result.method(),
                result.expiresAt(),
                result.requiredHeaders()
        );
    }

    @Override
    public Resource download(Long fileId) {
        MeetingFile entity = dataPermissionService.requireFileAccess(fileId);
        if (minioStorageService.isMinioUrl(entity.getFileUrl())) {
            byte[] bytes = minioStorageService.readAllBytes(entity.getFileUrl());
            return new ByteArrayResource(bytes) {
                @Override
                public String getFilename() {
                    return entity.getFileName();
                }
            };
        }
        return localFileStorageService.loadAsResource(entity.getFileUrl());
    }

    @Override
    public FileDownloadUrlResponse createDownloadUrl(Long fileId) {
        MeetingFile entity = dataPermissionService.requireFileAccess(fileId);
        if (minioStorageService.isMinioUrl(entity.getFileUrl())) {
            String url = minioStorageService.createPresignedDownloadUrl(
                    entity.getFileUrl(),
                    storageProperties.getPresignDownloadExpire(),
                    entity.getFileName()
            );
            Instant expiresAt = Instant.now().plus(storageProperties.getPresignDownloadExpire());
            return new FileDownloadUrlResponse(url, expiresAt);
        }
        return new FileDownloadUrlResponse("/api/v1/files/" + fileId + "/download", null);
    }

    @Override
    public List<MeetingFileResponse> listByMeetingId(Long meetingId) {
        dataPermissionService.requireMeetingAccess(meetingId);
        LambdaQueryWrapper<MeetingFile> wrapper = new LambdaQueryWrapper<MeetingFile>()
                .eq(MeetingFile::getMeetingId, meetingId)
                .orderByAsc(MeetingFile::getId);
        return meetingFileMapper.selectList(wrapper).stream()
                .map(this::toResponse)
                .toList();
    }

    private Long resolveUploadedBy(Long uploadedBy) {
        return dataPermissionService.resolveActingUserId(
                uploadedBy,
                "FILE_UPLOAD_DENIED",
                "SALES can only upload as current user"
        );
    }

    private MeetingFileResponse toResponse(MeetingFile entity) {
        return new MeetingFileResponse(
                entity.getId(),
                entity.getMeetingId(),
                entity.getFileType(),
                entity.getFileName(),
                entity.getFileUrl(),
                entity.getFileSize(),
                entity.getMimeType(),
                entity.getDurationSeconds(),
                entity.getFileHash(),
                entity.getUploadedBy(),
                entity.getUploadStatus(),
                entity.getCreatedAt()
        );
    }

    private String inferFileType(String mimeType) {
        if (mimeType != null && mimeType.startsWith("video/")) {
            return BizConstants.FileType.ORIGINAL_VIDEO;
        }
        return BizConstants.FileType.ORIGINAL_AUDIO;
    }

    private boolean useMinioProvider() {
        return "minio".equalsIgnoreCase(storageProperties.getActiveProvider());
    }

    private MeetingFile findByMeetingIdAndFileHash(Long meetingId, String fileHash) {
        if (!StringUtils.hasText(fileHash)) {
            return null;
        }
        return meetingFileMapper.selectOne(
                new LambdaQueryWrapper<MeetingFile>()
                        .eq(MeetingFile::getMeetingId, meetingId)
                        .eq(MeetingFile::getFileHash, fileHash)
                        .orderByDesc(MeetingFile::getId)
                        .last("LIMIT 1")
        );
    }

    private String normalizeFileHash(String fileHash) {
        if (!StringUtils.hasText(fileHash)) {
            return null;
        }
        String normalized = fileHash.trim().toLowerCase(Locale.ROOT);
        if (!SHA256_PATTERN.matcher(normalized).matches()) {
            throw new BusinessException("FILE_HASH_INVALID", "fileHash must be 64 hex characters");
        }
        return normalized;
    }

    private String resolveLocalFileUrl(String fileUrl) {
        if (!StringUtils.hasText(fileUrl)) {
            throw new BusinessException("FILE_URL_REQUIRED", "fileUrl is required");
        }
        return fileUrl.trim();
    }

    private String resolveObjectKey(String objectKey) {
        if (!StringUtils.hasText(objectKey)) {
            throw new BusinessException("OBJECT_KEY_REQUIRED", "objectKey is required in MinIO mode");
        }
        String normalized = minioStorageService.normalizeObjectKeyForClient(objectKey);
        if (!normalized.startsWith("sha256/")) {
            throw new BusinessException("OBJECT_KEY_FORBIDDEN", "objectKey must start with sha256/");
        }
        return normalized;
    }

    private void ensureIdempotentRequest(MeetingFile existing, String requestFileUrl) {
        String existingFileUrl = existing.getFileUrl() == null ? "" : existing.getFileUrl().trim();
        String incomingFileUrl = requestFileUrl == null ? "" : requestFileUrl.trim();
        if (!existingFileUrl.equals(incomingFileUrl)) {
            throw new BusinessException(
                    "FILE_IDEMPOTENCY_CONFLICT",
                    "Same meetingId + fileHash already exists but fileUrl differs"
            );
        }
    }

    private Integer probeDurationFromStoredFile(String fileUrl, String mimeType, String fileName) {
        byte[] bytes = readStoredFileBytes(fileUrl);
        if (bytes == null) {
            return null;
        }
        try {
            return mediaDurationProbeService.probeFromBytes(bytes, mimeType, fileName);
        } catch (Exception ex) {
            return null;
        }
    }

    private void verifyStoredFileHash(String fileUrl, String expectedHash) {
        byte[] bytes = readStoredFileBytes(fileUrl);
        if (bytes == null) {
            throw new BusinessException("FILE_HASH_UNVERIFIABLE", "Unable to verify file hash for fileUrl");
        }
        String actualHash = sha256(bytes);
        if (!expectedHash.equals(actualHash)) {
            throw new BusinessException("FILE_HASH_MISMATCH", "Uploaded file hash does not match the declared fileHash");
        }
    }

    private byte[] readStoredFileBytes(String fileUrl) {
        if (minioStorageService.isMinioUrl(fileUrl)) {
            return minioStorageService.readAllBytes(fileUrl);
        }
        if (StringUtils.hasText(fileUrl) && !fileUrl.startsWith("http://") && !fileUrl.startsWith("https://")) {
            return localFileStorageService.readAllBytes(fileUrl);
        }
        return null;
    }

    private void validateFileType(String fileType) {
        if (!BizConstants.FileType.ORIGINAL_AUDIO.equals(fileType)
                && !BizConstants.FileType.ORIGINAL_VIDEO.equals(fileType)
                && !BizConstants.FileType.EXTRACTED_AUDIO.equals(fileType)) {
            throw new BusinessException("FILE_TYPE_INVALID", "Unsupported fileType: " + fileType);
        }
    }

    private String sha256(MultipartFile file) {
        try (InputStream inputStream = file.getInputStream()) {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] buffer = new byte[4096];
            int read;
            while ((read = inputStream.read(buffer)) != -1) {
                digest.update(buffer, 0, read);
            }
            return hexDigest(digest.digest());
        } catch (IOException ex) {
            throw new BusinessException("FILE_HASH_FAILED", "Failed to read uploaded file for hash");
        } catch (NoSuchAlgorithmException ex) {
            throw new BusinessException("FILE_HASH_FAILED", "SHA-256 algorithm not available");
        }
    }

    private String sha256(byte[] bytes) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return hexDigest(digest.digest(bytes));
        } catch (NoSuchAlgorithmException ex) {
            throw new BusinessException("FILE_HASH_FAILED", "SHA-256 algorithm not available");
        }
    }

    private String hexDigest(byte[] hash) {
        StringBuilder sb = new StringBuilder(hash.length * 2);
        for (byte b : hash) {
            sb.append(String.format("%02x", b));
        }
        return sb.toString();
    }
}

package com.aimeeting.platform.storage.service;

import com.aimeeting.platform.common.exception.BusinessException;
import com.aimeeting.platform.storage.config.MinioStorageProperties;
import io.minio.BucketExistsArgs;
import io.minio.GetObjectArgs;
import io.minio.GetObjectResponse;
import io.minio.GetPresignedObjectUrlArgs;
import io.minio.MakeBucketArgs;
import io.minio.MinioClient;
import io.minio.PutObjectArgs;
import io.minio.StatObjectArgs;
import io.minio.errors.ErrorResponseException;
import io.minio.http.Method;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import java.io.InputStream;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.Locale;

@Service
public class MinioStorageService {

    private static final String URL_PREFIX = "minio://";

    private final MinioStorageProperties properties;
    private volatile MinioClient minioClient;
    private volatile boolean bucketEnsured;

    public MinioStorageService(MinioStorageProperties properties) {
        this.properties = properties;
    }

    public PresignedUploadResult createPresignedUpload(
            String originalFileName,
            String mimeType,
            String fileHash,
            Duration expire
    ) {
        ensureBucket();
        String bucket = requireBucket();
        String objectKey = buildObjectKey(originalFileName, fileHash);
        Duration effectiveExpire = normalizeExpire(expire);

        try {
            String uploadUrl = client().getPresignedObjectUrl(
                    GetPresignedObjectUrlArgs.builder()
                            .method(Method.PUT)
                            .bucket(bucket)
                            .object(objectKey)
                            .expiry(toPresignSeconds(effectiveExpire))
                            .build()
            );

            Map<String, String> headers = new LinkedHashMap<>();
            if (StringUtils.hasText(mimeType)) {
                headers.put("Content-Type", mimeType.trim());
            }
            return new PresignedUploadResult(
                    uploadUrl,
                    toStorageUrl(bucket, objectKey),
                    objectKey,
                    "PUT",
                    Instant.now().plus(effectiveExpire),
                    headers
            );
        } catch (Exception ex) {
            throw new BusinessException("MINIO_PRESIGN_UPLOAD_FAILED", "Failed to create MinIO upload URL: " + ex.getMessage());
        }
    }

    public String createPresignedDownloadUrl(String storageUrl, Duration expire, String downloadFileName) {
        ensureBucket();
        ParsedObject object = parseStorageUrl(storageUrl);
        Duration effectiveExpire = normalizeExpire(expire);

        try {
            GetPresignedObjectUrlArgs.Builder builder = GetPresignedObjectUrlArgs.builder()
                    .method(Method.GET)
                    .bucket(object.bucket())
                    .object(object.objectKey())
                    .expiry(toPresignSeconds(effectiveExpire));

            if (StringUtils.hasText(downloadFileName)) {
                Map<String, String> query = new LinkedHashMap<>();
                query.put("response-content-disposition", "attachment; filename=\"" + downloadFileName + "\"");
                builder.extraQueryParams(query);
            }

            return client().getPresignedObjectUrl(builder.build());
        } catch (Exception ex) {
            throw new BusinessException("MINIO_PRESIGN_DOWNLOAD_FAILED", "Failed to create MinIO download URL: " + ex.getMessage());
        }
    }

    public String store(MultipartFile file) {
        return store(file, null);
    }

    public String store(MultipartFile file, String fileHash) {
        if (file == null || file.isEmpty()) {
            throw new BusinessException("FILE_EMPTY", "Uploaded file is empty");
        }

        ensureBucket();
        String bucket = requireBucket();
        String objectKey = buildObjectKey(file.getOriginalFilename(), fileHash);
        String contentType = StringUtils.hasText(file.getContentType()) ? file.getContentType() : "application/octet-stream";

        try (InputStream inputStream = file.getInputStream()) {
            client().putObject(
                    PutObjectArgs.builder()
                            .bucket(bucket)
                            .object(objectKey)
                            .stream(inputStream, file.getSize(), -1)
                            .contentType(contentType)
                            .build()
            );
            return toStorageUrl(bucket, objectKey);
        } catch (Exception ex) {
            throw new BusinessException("MINIO_STORE_FAILED", "Failed to upload file to MinIO: " + ex.getMessage());
        }
    }

    public byte[] readAllBytes(String storageUrl) {
        ensureBucket();
        ParsedObject object = parseStorageUrl(storageUrl);
        try (GetObjectResponse response = client().getObject(
                GetObjectArgs.builder()
                        .bucket(object.bucket())
                        .object(object.objectKey())
                        .build()
        )) {
            return response.readAllBytes();
        } catch (Exception ex) {
            throw new BusinessException("MINIO_READ_FAILED", "Failed to read MinIO object: " + ex.getMessage());
        }
    }

    public void assertObjectExistsByObjectKey(String objectKey) {
        ensureBucket();
        String normalizedObjectKey = normalizeObjectKey(objectKey);
        try {
            client().statObject(
                    StatObjectArgs.builder()
                            .bucket(requireBucket())
                            .object(normalizedObjectKey)
                            .build()
            );
        } catch (ErrorResponseException ex) {
            if (isObjectNotFound(ex)) {
                throw new BusinessException(
                        "MINIO_OBJECT_NOT_FOUND",
                        "MinIO object not found: " + normalizedObjectKey
                );
            }
            throw new BusinessException("MINIO_OBJECT_STAT_FAILED", "Failed to stat MinIO object: " + ex.getMessage());
        } catch (Exception ex) {
            throw new BusinessException("MINIO_OBJECT_STAT_FAILED", "Failed to stat MinIO object: " + ex.getMessage());
        }
    }

    public String toStorageUrlByObjectKey(String objectKey) {
        return toStorageUrl(requireBucket(), normalizeObjectKey(objectKey));
    }

    public String normalizeObjectKeyForClient(String objectKey) {
        return normalizeObjectKey(objectKey);
    }

    public boolean isMinioUrl(String storageUrl) {
        return StringUtils.hasText(storageUrl) && storageUrl.startsWith(URL_PREFIX);
    }

    private synchronized void ensureBucket() {
        if (bucketEnsured) {
            return;
        }
        String bucket = requireBucket();
        try {
            boolean exists = client().bucketExists(
                    BucketExistsArgs.builder()
                            .bucket(bucket)
                            .build()
            );
            if (!exists) {
                client().makeBucket(
                        MakeBucketArgs.builder()
                                .bucket(bucket)
                                .build()
                );
            }
            bucketEnsured = true;
        } catch (Exception ex) {
            throw new BusinessException("MINIO_BUCKET_INIT_FAILED", "Failed to init MinIO bucket: " + ex.getMessage());
        }
    }

    private MinioClient client() {
        MinioClient current = minioClient;
        if (current != null) {
            return current;
        }
        synchronized (this) {
            if (minioClient == null) {
                minioClient = MinioClient.builder()
                        .endpoint(requireEndpoint())
                        .credentials(requireAccessKey(), requireSecretKey())
                        .build();
            }
            return minioClient;
        }
    }

    private ParsedObject parseStorageUrl(String storageUrl) {
        if (!isMinioUrl(storageUrl)) {
            return new ParsedObject(requireBucket(), normalizeObjectKey(storageUrl));
        }
        String rest = storageUrl.substring(URL_PREFIX.length());
        int separator = rest.indexOf('/');
        if (separator <= 0 || separator == rest.length() - 1) {
            throw new BusinessException("MINIO_URL_INVALID", "Invalid MinIO URL: " + storageUrl);
        }
        String bucket = rest.substring(0, separator);
        String objectKey = normalizeObjectKey(rest.substring(separator + 1));
        String configuredBucket = requireBucket();
        if (!configuredBucket.equals(bucket)) {
            throw new BusinessException(
                    "MINIO_BUCKET_FORBIDDEN",
                    "Bucket [" + bucket + "] is not allowed, expected [" + configuredBucket + "]"
            );
        }
        return new ParsedObject(bucket, objectKey);
    }

    private String buildObjectKey(String originalFileName, String fileHash) {
        String extension = getExtension(originalFileName);
        if (StringUtils.hasText(fileHash)) {
            return "sha256/" + normalizeHash(fileHash) + extension;
        }
        LocalDate now = LocalDate.now();
        return now.getYear() + "/" + now.getMonthValue() + "/" + UUID.randomUUID() + extension;
    }

    private String normalizeHash(String fileHash) {
        return fileHash.trim().toLowerCase(Locale.ROOT);
    }

    private String getExtension(String originalFileName) {
        if (!StringUtils.hasText(originalFileName)) {
            return "";
        }
        int index = originalFileName.lastIndexOf('.');
        if (index < 0 || index == originalFileName.length() - 1) {
            return "";
        }
        return originalFileName.substring(index);
    }

    private Duration normalizeExpire(Duration duration) {
        if (duration == null || duration.isZero() || duration.isNegative()) {
            return Duration.ofMinutes(10);
        }
        return duration;
    }

    private int toPresignSeconds(Duration duration) {
        long seconds = duration.getSeconds();
        if (seconds < 1) {
            return 1;
        }
        if (seconds > 7L * 24 * 3600) {
            return (int) (7L * 24 * 3600);
        }
        return (int) seconds;
    }

    private String normalizeObjectKey(String objectKey) {
        if (!StringUtils.hasText(objectKey)) {
            throw new BusinessException("MINIO_OBJECT_KEY_MISSING", "MinIO object key is empty");
        }
        String normalized = objectKey.startsWith("/") ? objectKey.substring(1) : objectKey;
        if (!StringUtils.hasText(normalized)) {
            throw new BusinessException("MINIO_OBJECT_KEY_MISSING", "MinIO object key is empty");
        }
        return normalized;
    }

    private String toStorageUrl(String bucket, String objectKey) {
        return URL_PREFIX + bucket + "/" + objectKey;
    }

    private String requireEndpoint() {
        if (!StringUtils.hasText(properties.getEndpoint())) {
            throw new BusinessException("MINIO_ENDPOINT_MISSING", "storage.minio.endpoint is required");
        }
        return properties.getEndpoint().trim();
    }

    private String requireAccessKey() {
        if (!StringUtils.hasText(properties.getAccessKey())) {
            throw new BusinessException("MINIO_ACCESS_KEY_MISSING", "storage.minio.access-key is required");
        }
        return properties.getAccessKey().trim();
    }

    private String requireSecretKey() {
        if (!StringUtils.hasText(properties.getSecretKey())) {
            throw new BusinessException("MINIO_SECRET_KEY_MISSING", "storage.minio.secret-key is required");
        }
        return properties.getSecretKey().trim();
    }

    private String requireBucket() {
        if (!StringUtils.hasText(properties.getBucket())) {
            throw new BusinessException("MINIO_BUCKET_MISSING", "storage.minio.bucket is required");
        }
        return properties.getBucket().trim();
    }

    private boolean isObjectNotFound(ErrorResponseException ex) {
        if (ex == null || ex.errorResponse() == null || ex.errorResponse().code() == null) {
            return false;
        }
        String code = ex.errorResponse().code();
        return "NoSuchKey".equalsIgnoreCase(code)
                || "NoSuchObject".equalsIgnoreCase(code)
                || "NoSuchBucket".equalsIgnoreCase(code);
    }

    private record ParsedObject(String bucket, String objectKey) {
    }

    public record PresignedUploadResult(
            String uploadUrl,
            String fileUrl,
            String objectKey,
            String method,
            Instant expiresAt,
            Map<String, String> requiredHeaders
    ) {
    }
}

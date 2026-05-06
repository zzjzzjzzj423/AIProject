package com.aimeeting.platform.storage.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.net.URI;

@Component
public class StorageStartupLogger {

    private static final Logger log = LoggerFactory.getLogger(StorageStartupLogger.class);

    private final StorageProperties storageProperties;
    private final MinioStorageProperties minioStorageProperties;
    private final LocalStorageProperties localStorageProperties;

    public StorageStartupLogger(
            StorageProperties storageProperties,
            MinioStorageProperties minioStorageProperties,
            LocalStorageProperties localStorageProperties
    ) {
        this.storageProperties = storageProperties;
        this.minioStorageProperties = minioStorageProperties;
        this.localStorageProperties = localStorageProperties;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void logStorageConfig() {
        String provider = normalizeProvider(storageProperties.getActiveProvider());
        log.info(
                "Storage config loaded: activeProvider={}, presignUploadExpire={}, presignDownloadExpire={}",
                provider,
                storageProperties.getPresignUploadExpire(),
                storageProperties.getPresignDownloadExpire()
        );

        if ("minio".equals(provider)) {
            String endpoint = minioStorageProperties.getEndpoint();
            log.info(
                    "MinIO config loaded: endpoint={}, bucket={}, accessKey={}",
                    endpoint,
                    minioStorageProperties.getBucket(),
                    mask(minioStorageProperties.getAccessKey())
            );
            if (looksLikeConsolePort(endpoint)) {
                log.warn(
                        "MinIO endpoint [{}] looks like a console port (9090/9001). " +
                                "Use S3 API port (usually 9000) for backend access.",
                        endpoint
                );
            }
            return;
        }

        log.info("Local storage config loaded: rootDir={}", localStorageProperties.getRootDir());
    }

    private String normalizeProvider(String provider) {
        if (!StringUtils.hasText(provider)) {
            return "local";
        }
        return provider.trim().toLowerCase();
    }

    private boolean looksLikeConsolePort(String endpoint) {
        if (!StringUtils.hasText(endpoint)) {
            return false;
        }
        String normalized = endpoint.trim();
        try {
            int port = URI.create(normalized).getPort();
            return port == 9090 || port == 9001;
        } catch (Exception ex) {
            return normalized.contains(":9090") || normalized.contains(":9001");
        }
    }

    private String mask(String accessKey) {
        if (!StringUtils.hasText(accessKey)) {
            return "<empty>";
        }
        String value = accessKey.trim();
        if (value.length() <= 2) {
            return "**";
        }
        return value.substring(0, 2) + "***" + value.substring(value.length() - 1);
    }
}

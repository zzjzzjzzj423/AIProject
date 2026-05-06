package com.aimeeting.platform.storage.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

@ConfigurationProperties(prefix = "storage")
public class StorageProperties {

    private String activeProvider = "local";
    private Duration presignUploadExpire = Duration.ofMinutes(10);
    private Duration presignDownloadExpire = Duration.ofMinutes(10);

    public String getActiveProvider() {
        return activeProvider;
    }

    public void setActiveProvider(String activeProvider) {
        this.activeProvider = activeProvider;
    }

    public Duration getPresignUploadExpire() {
        return presignUploadExpire;
    }

    public void setPresignUploadExpire(Duration presignUploadExpire) {
        this.presignUploadExpire = presignUploadExpire;
    }

    public Duration getPresignDownloadExpire() {
        return presignDownloadExpire;
    }

    public void setPresignDownloadExpire(Duration presignDownloadExpire) {
        this.presignDownloadExpire = presignDownloadExpire;
    }
}

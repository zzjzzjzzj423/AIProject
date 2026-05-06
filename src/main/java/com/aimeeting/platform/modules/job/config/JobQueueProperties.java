package com.aimeeting.platform.modules.job.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "job.queue")
public class JobQueueProperties {

    private boolean enabled = true;
    private String executeExchange = "meeting.job.exchange";
    private String executeQueue = "meeting.job.execute";
    private String executeRoutingKey = "meeting.job.execute";
    private String dlqExchange = "meeting.job.dlx";
    private String dlqQueue = "meeting.job.dlq";
    private String dlqRoutingKey = "meeting.job.dlq";
    private int publisherBatchSize = 50;
    private int publisherFixedDelayMs = 1000;
    private int publisherRetryDelaySeconds = 10;
    private int publisherMaxRetryCount = 10;
    private int notReadyDelaySeconds = 8;
    private int retryBaseDelaySeconds = 20;

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public String getExecuteExchange() {
        return executeExchange;
    }

    public void setExecuteExchange(String executeExchange) {
        this.executeExchange = executeExchange;
    }

    public String getExecuteQueue() {
        return executeQueue;
    }

    public void setExecuteQueue(String executeQueue) {
        this.executeQueue = executeQueue;
    }

    public String getExecuteRoutingKey() {
        return executeRoutingKey;
    }

    public void setExecuteRoutingKey(String executeRoutingKey) {
        this.executeRoutingKey = executeRoutingKey;
    }

    public String getDlqExchange() {
        return dlqExchange;
    }

    public void setDlqExchange(String dlqExchange) {
        this.dlqExchange = dlqExchange;
    }

    public String getDlqQueue() {
        return dlqQueue;
    }

    public void setDlqQueue(String dlqQueue) {
        this.dlqQueue = dlqQueue;
    }

    public String getDlqRoutingKey() {
        return dlqRoutingKey;
    }

    public void setDlqRoutingKey(String dlqRoutingKey) {
        this.dlqRoutingKey = dlqRoutingKey;
    }

    public int getPublisherBatchSize() {
        return publisherBatchSize;
    }

    public void setPublisherBatchSize(int publisherBatchSize) {
        this.publisherBatchSize = publisherBatchSize;
    }

    public int getPublisherFixedDelayMs() {
        return publisherFixedDelayMs;
    }

    public void setPublisherFixedDelayMs(int publisherFixedDelayMs) {
        this.publisherFixedDelayMs = publisherFixedDelayMs;
    }

    public int getPublisherRetryDelaySeconds() {
        return publisherRetryDelaySeconds;
    }

    public void setPublisherRetryDelaySeconds(int publisherRetryDelaySeconds) {
        this.publisherRetryDelaySeconds = publisherRetryDelaySeconds;
    }

    public int getPublisherMaxRetryCount() {
        return publisherMaxRetryCount;
    }

    public void setPublisherMaxRetryCount(int publisherMaxRetryCount) {
        this.publisherMaxRetryCount = publisherMaxRetryCount;
    }

    public int getNotReadyDelaySeconds() {
        return notReadyDelaySeconds;
    }

    public void setNotReadyDelaySeconds(int notReadyDelaySeconds) {
        this.notReadyDelaySeconds = notReadyDelaySeconds;
    }

    public int getRetryBaseDelaySeconds() {
        return retryBaseDelaySeconds;
    }

    public void setRetryBaseDelaySeconds(int retryBaseDelaySeconds) {
        this.retryBaseDelaySeconds = retryBaseDelaySeconds;
    }
}

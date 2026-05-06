package com.aimeeting.platform.ai.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

@ConfigurationProperties(prefix = "ai.guard")
public class AiGuardProperties {

    private boolean enabled = true;
    private boolean failOpen = true;
    private String redisKeyPrefix = "ai:guard";
    private int inFlightLockSeconds = 120;
    private LimitRule userRateLimit = new LimitRule(20, 20, 60);
    private LimitRule providerRateLimit = new LimitRule(10, 10, 1);
    private Map<String, LimitRule> jobTypeRateLimit = new HashMap<>();
    private CircuitBreaker circuitBreaker = new CircuitBreaker();
    private DailyBudget dailyBudget = new DailyBudget();

    public AiGuardProperties() {
        jobTypeRateLimit.put("LLM_ANALYSIS", new LimitRule(100, 100, 60));
        jobTypeRateLimit.put("ASR_TRANSCRIBE", new LimitRule(30, 30, 60));
    }

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public boolean isFailOpen() {
        return failOpen;
    }

    public void setFailOpen(boolean failOpen) {
        this.failOpen = failOpen;
    }

    public String getRedisKeyPrefix() {
        return redisKeyPrefix;
    }

    public void setRedisKeyPrefix(String redisKeyPrefix) {
        this.redisKeyPrefix = redisKeyPrefix;
    }

    public int getInFlightLockSeconds() {
        return inFlightLockSeconds;
    }

    public void setInFlightLockSeconds(int inFlightLockSeconds) {
        this.inFlightLockSeconds = inFlightLockSeconds;
    }

    public LimitRule getUserRateLimit() {
        return userRateLimit;
    }

    public void setUserRateLimit(LimitRule userRateLimit) {
        this.userRateLimit = userRateLimit;
    }

    public LimitRule getProviderRateLimit() {
        return providerRateLimit;
    }

    public void setProviderRateLimit(LimitRule providerRateLimit) {
        this.providerRateLimit = providerRateLimit;
    }

    public Map<String, LimitRule> getJobTypeRateLimit() {
        return jobTypeRateLimit;
    }

    public void setJobTypeRateLimit(Map<String, LimitRule> jobTypeRateLimit) {
        this.jobTypeRateLimit = jobTypeRateLimit;
    }

    public CircuitBreaker getCircuitBreaker() {
        return circuitBreaker;
    }

    public void setCircuitBreaker(CircuitBreaker circuitBreaker) {
        this.circuitBreaker = circuitBreaker;
    }

    public DailyBudget getDailyBudget() {
        return dailyBudget;
    }

    public void setDailyBudget(DailyBudget dailyBudget) {
        this.dailyBudget = dailyBudget;
    }

    public LimitRule findJobTypeLimit(String jobType) {
        if (jobType == null) {
            return null;
        }
        return jobTypeRateLimit.get(jobType.trim().toUpperCase(Locale.ROOT));
    }

    public static class LimitRule {

        private int capacity;
        private int refillTokens;
        private int refillSeconds;

        public LimitRule() {
        }

        public LimitRule(int capacity, int refillTokens, int refillSeconds) {
            this.capacity = capacity;
            this.refillTokens = refillTokens;
            this.refillSeconds = refillSeconds;
        }

        public boolean enabled() {
            return capacity > 0 && refillTokens > 0 && refillSeconds > 0;
        }

        public int getCapacity() {
            return capacity;
        }

        public void setCapacity(int capacity) {
            this.capacity = capacity;
        }

        public int getRefillTokens() {
            return refillTokens;
        }

        public void setRefillTokens(int refillTokens) {
            this.refillTokens = refillTokens;
        }

        public int getRefillSeconds() {
            return refillSeconds;
        }

        public void setRefillSeconds(int refillSeconds) {
            this.refillSeconds = refillSeconds;
        }
    }

    public static class CircuitBreaker {

        private int failureThreshold = 5;
        private int failureWindowSeconds = 60;
        private int openSeconds = 30;

        public int getFailureThreshold() {
            return failureThreshold;
        }

        public void setFailureThreshold(int failureThreshold) {
            this.failureThreshold = failureThreshold;
        }

        public int getFailureWindowSeconds() {
            return failureWindowSeconds;
        }

        public void setFailureWindowSeconds(int failureWindowSeconds) {
            this.failureWindowSeconds = failureWindowSeconds;
        }

        public int getOpenSeconds() {
            return openSeconds;
        }

        public void setOpenSeconds(int openSeconds) {
            this.openSeconds = openSeconds;
        }
    }

    public static class DailyBudget {

        private int globalMaxCalls = 0;
        private int userMaxCalls = 0;

        public int getGlobalMaxCalls() {
            return globalMaxCalls;
        }

        public void setGlobalMaxCalls(int globalMaxCalls) {
            this.globalMaxCalls = globalMaxCalls;
        }

        public int getUserMaxCalls() {
            return userMaxCalls;
        }

        public void setUserMaxCalls(int userMaxCalls) {
            this.userMaxCalls = userMaxCalls;
        }
    }
}

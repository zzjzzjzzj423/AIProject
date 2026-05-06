package com.aimeeting.platform.ai.guard;

import com.aimeeting.platform.ai.config.AiGuardProperties;
import com.aimeeting.platform.common.exception.AiProviderException;
import com.aimeeting.platform.security.context.CurrentRequestUser;
import com.aimeeting.platform.security.context.RequestUserContextHolder;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;

@Service
public class AiInvocationGuardService {

    private static final Logger log = LoggerFactory.getLogger(AiInvocationGuardService.class);
    private static final String INTERNAL_CODE_PREFIX = "AI_GUARD_";
    private static final DefaultRedisScript<Long> UNLOCK_SCRIPT = buildUnlockScript();

    private final AiGuardProperties aiGuardProperties;
    private final RedisTokenBucketLimiter redisTokenBucketLimiter;
    private final StringRedisTemplate stringRedisTemplate;

    public AiInvocationGuardService(
            AiGuardProperties aiGuardProperties,
            RedisTokenBucketLimiter redisTokenBucketLimiter,
            StringRedisTemplate stringRedisTemplate
    ) {
        this.aiGuardProperties = aiGuardProperties;
        this.redisTokenBucketLimiter = redisTokenBucketLimiter;
        this.stringRedisTemplate = stringRedisTemplate;
    }

    public <T> T executeWithGuard(
            AiCallType callType,
            String providerName,
            String requestFingerprint,
            Supplier<T> invocation
    ) {
        if (!aiGuardProperties.isEnabled()) {
            return invocation.get();
        }

        GuardContext context = buildContext(callType, providerName, requestFingerprint);
        String lockToken = UUID.randomUUID().toString();
        boolean lockAcquired = false;
        try {
            enforceCircuitBreaker(context);
            lockAcquired = tryAcquireInFlightLock(context.inFlightKey(), lockToken);
            if (!lockAcquired) {
                throw new AiProviderException(
                        "AI_GUARD_INFLIGHT_DUPLICATE",
                        "Same AI request is already in progress, please retry later",
                        true
                );
            }

            enforceRateLimit(context);
            enforceDailyBudget(context);

            T result = invocation.get();
            onSuccess(context);
            return result;
        } catch (RuntimeException ex) {
            onFailure(context, ex);
            throw ex;
        } finally {
            if (lockAcquired) {
                releaseInFlightLock(context.inFlightKey(), lockToken);
            }
        }
    }

    private GuardContext buildContext(AiCallType callType, String providerName, String requestFingerprint) {
        String provider = StringUtils.hasText(providerName) ? providerName.trim().toLowerCase() : "unknown";
        String fingerprint = StringUtils.hasText(requestFingerprint) ? requestFingerprint.trim().toLowerCase() : "none";
        AiInvocationContext invocationContext = AiInvocationContextHolder.get();
        Long userId = invocationContext == null ? null : invocationContext.userId();
        String jobType = invocationContext == null ? null : invocationContext.jobType();
        Long meetingId = invocationContext == null ? null : invocationContext.meetingId();

        if (userId == null) {
            CurrentRequestUser requestUser = RequestUserContextHolder.get();
            if (requestUser != null) {
                userId = requestUser.userId();
            }
        }

        if (!StringUtils.hasText(jobType)) {
            jobType = callType == AiCallType.LLM ? "LLM_DIRECT" : "ASR_DIRECT";
        }
        return new GuardContext(
                callType,
                provider,
                fingerprint,
                userId,
                meetingId,
                jobType.trim().toUpperCase(),
                normalizePrefix(aiGuardProperties.getRedisKeyPrefix())
        );
    }

    private String normalizePrefix(String prefix) {
        if (!StringUtils.hasText(prefix)) {
            return "ai:guard";
        }
        return prefix.trim();
    }

    private void enforceCircuitBreaker(GuardContext context) {
        String open = executeRedis(
                () -> stringRedisTemplate.opsForValue().get(context.circuitOpenKey()),
                null,
                "read circuit state"
        );
        if (open != null) {
            throw new AiProviderException(
                    "AI_GUARD_CIRCUIT_OPEN",
                    "AI provider circuit is open: " + context.provider(),
                    true
            );
        }
    }

    private boolean tryAcquireInFlightLock(String key, String token) {
        Boolean acquired = executeRedis(
                () -> stringRedisTemplate.opsForValue().setIfAbsent(
                        key,
                        token,
                        Duration.ofSeconds(Math.max(5, aiGuardProperties.getInFlightLockSeconds()))
                ),
                Boolean.TRUE,
                "acquire in-flight lock"
        );
        return Boolean.TRUE.equals(acquired);
    }

    private void releaseInFlightLock(String key, String token) {
        executeRedisSilently(
                () -> stringRedisTemplate.execute(UNLOCK_SCRIPT, List.of(key), token),
                0L,
                "release in-flight lock"
        );
    }

    private void enforceRateLimit(GuardContext context) {
        if (context.userId() != null) {
            RateLimitDecision userDecision = executeRedis(
                    () -> redisTokenBucketLimiter.tryConsume(context.userRateKey(), aiGuardProperties.getUserRateLimit()),
                    RateLimitDecision.allow(),
                    "consume user token"
            );
            if (!userDecision.allowed()) {
                throw rateLimitExceeded("AI_GUARD_RATE_LIMITED_USER", context, userDecision.retryAfterMillis());
            }
        }

        RateLimitDecision providerDecision = executeRedis(
                () -> redisTokenBucketLimiter.tryConsume(context.providerRateKey(), aiGuardProperties.getProviderRateLimit()),
                RateLimitDecision.allow(),
                "consume provider token"
        );
        if (!providerDecision.allowed()) {
            throw rateLimitExceeded("AI_GUARD_RATE_LIMITED_PROVIDER", context, providerDecision.retryAfterMillis());
        }

        AiGuardProperties.LimitRule jobLimit = aiGuardProperties.findJobTypeLimit(context.jobType());
        if (jobLimit == null || !jobLimit.enabled()) {
            return;
        }

        RateLimitDecision jobDecision = executeRedis(
                () -> redisTokenBucketLimiter.tryConsume(context.jobTypeRateKey(), jobLimit),
                RateLimitDecision.allow(),
                "consume job token"
        );
        if (!jobDecision.allowed()) {
            throw rateLimitExceeded("AI_GUARD_RATE_LIMITED_JOB", context, jobDecision.retryAfterMillis());
        }
    }

    private AiProviderException rateLimitExceeded(String code, GuardContext context, long retryAfterMillis) {
        long retryAfterSeconds = Math.max(1, retryAfterMillis / 1000);
        return new AiProviderException(
                code,
                "AI rate limit exceeded: provider=" + context.provider()
                        + ", jobType=" + context.jobType()
                        + ", retryAfter=" + retryAfterSeconds + "s",
                true
        );
    }

    private void enforceDailyBudget(GuardContext context) {
        AiGuardProperties.DailyBudget budget = aiGuardProperties.getDailyBudget();
        if (budget == null) {
            return;
        }
        int globalMax = budget.getGlobalMaxCalls();
        int userMax = budget.getUserMaxCalls();
        if (globalMax <= 0 && (context.userId() == null || userMax <= 0)) {
            return;
        }

        long expireSeconds = secondsUntilTomorrow() + 300;
        String day = LocalDate.now().toString();
        if (globalMax > 0) {
            String globalKey = context.globalDailyBudgetKey(day);
            long globalCount = incrementWithExpire(globalKey, expireSeconds);
            if (globalCount > globalMax) {
                decrementSilently(globalKey);
                throw new AiProviderException(
                        "AI_GUARD_DAILY_BUDGET_EXCEEDED",
                        "Global AI daily budget exceeded",
                        true
                );
            }
        }
        if (context.userId() != null && userMax > 0) {
            String userKey = context.userDailyBudgetKey(day);
            long userCount = incrementWithExpire(userKey, expireSeconds);
            if (userCount > userMax) {
                decrementSilently(userKey);
                throw new AiProviderException(
                        "AI_GUARD_DAILY_BUDGET_EXCEEDED",
                        "User AI daily budget exceeded for userId=" + context.userId(),
                        true
                );
            }
        }
    }

    private long incrementWithExpire(String key, long expireSeconds) {
        Long incremented = executeRedis(
                () -> stringRedisTemplate.opsForValue().increment(key),
                1L,
                "increment budget counter"
        );
        if (incremented != null && incremented == 1L) {
            executeRedis(
                    () -> stringRedisTemplate.expire(key, Duration.ofSeconds(Math.max(60, expireSeconds))),
                    Boolean.TRUE,
                    "set budget counter expire"
            );
        }
        return incremented == null ? 1L : incremented;
    }

    private void decrementSilently(String key) {
        executeRedis(
                () -> stringRedisTemplate.opsForValue().decrement(key),
                0L,
                "decrement budget counter"
        );
    }

    private void onSuccess(GuardContext context) {
        executeRedisSilently(
                () -> stringRedisTemplate.delete(context.circuitFailureKey()),
                Boolean.TRUE,
                "clear circuit counter"
        );
    }

    private void onFailure(GuardContext context, RuntimeException ex) {
        if (!shouldCountCircuitFailure(ex)) {
            return;
        }

        AiGuardProperties.CircuitBreaker circuitBreaker = aiGuardProperties.getCircuitBreaker();
        if (circuitBreaker == null
                || circuitBreaker.getFailureThreshold() <= 0
                || circuitBreaker.getFailureWindowSeconds() <= 0
                || circuitBreaker.getOpenSeconds() <= 0) {
            return;
        }

        Long failureCount = executeRedisSilently(
                () -> stringRedisTemplate.opsForValue().increment(context.circuitFailureKey()),
                0L,
                "increment circuit failure count"
        );
        if (failureCount == null || failureCount <= 0) {
            return;
        }

        if (failureCount == 1L) {
            executeRedisSilently(
                    () -> stringRedisTemplate.expire(
                            context.circuitFailureKey(),
                            Duration.ofSeconds(circuitBreaker.getFailureWindowSeconds())
                    ),
                    Boolean.TRUE,
                    "set circuit failure window"
            );
        }

        if (failureCount >= circuitBreaker.getFailureThreshold()) {
            executeRedisSilently(
                    () -> {
                        stringRedisTemplate.opsForValue().set(
                                context.circuitOpenKey(),
                                "1",
                                Duration.ofSeconds(circuitBreaker.getOpenSeconds())
                        );
                        return Boolean.TRUE;
                    },
                    Boolean.TRUE,
                    "open circuit"
            );
            executeRedisSilently(
                    () -> stringRedisTemplate.delete(context.circuitFailureKey()),
                    Boolean.TRUE,
                    "clear circuit failures after open"
            );
            log.warn(
                    "AI circuit opened: provider={}, callType={}, failures={}",
                    context.provider(),
                    context.callType(),
                    failureCount
            );
        }
    }

    private boolean shouldCountCircuitFailure(RuntimeException ex) {
        if (!(ex instanceof AiProviderException aiProviderException)) {
            return true;
        }
        if (!aiProviderException.isRetryable()) {
            return false;
        }
        String errorCode = aiProviderException.getErrorCode();
        if (!StringUtils.hasText(errorCode)) {
            return true;
        }
        return !errorCode.startsWith(INTERNAL_CODE_PREFIX);
    }

    private long secondsUntilTomorrow() {
        return Duration.between(
                java.time.LocalDateTime.now(),
                LocalDate.now().plusDays(1).atStartOfDay()
        ).getSeconds();
    }

    private <T> T executeRedis(Supplier<T> operation, T failOpenValue, String operationName) {
        try {
            return operation.get();
        } catch (Exception ex) {
            if (aiGuardProperties.isFailOpen()) {
                log.warn("AI guard fail-open: {} failed, cause={}", operationName, ex.getMessage());
                return failOpenValue;
            }
            throw new AiProviderException(
                    "AI_GUARD_REDIS_UNAVAILABLE",
                    "AI guard unavailable while trying to " + operationName,
                    true,
                    ex
            );
        }
    }

    private <T> T executeRedisSilently(Supplier<T> operation, T fallbackValue, String operationName) {
        try {
            return operation.get();
        } catch (Exception ex) {
            log.warn("AI guard post-action ignored: {} failed, cause={}", operationName, ex.getMessage());
            return fallbackValue;
        }
    }

    private static DefaultRedisScript<Long> buildUnlockScript() {
        DefaultRedisScript<Long> script = new DefaultRedisScript<>();
        script.setResultType(Long.class);
        script.setScriptText("""
                if redis.call('GET', KEYS[1]) == ARGV[1] then
                  return redis.call('DEL', KEYS[1])
                end
                return 0
                """);
        return script;
    }

    private record GuardContext(
            AiCallType callType,
            String provider,
            String requestFingerprint,
            Long userId,
            Long meetingId,
            String jobType,
            String prefix
    ) {

        String inFlightKey() {
            return prefix + ":inflight:" + callType.name().toLowerCase() + ":" + provider + ":" + requestFingerprint;
        }

        String userRateKey() {
            return prefix + ":ratelimit:user:" + userId + ":" + callType.name().toLowerCase();
        }

        String providerRateKey() {
            return prefix + ":ratelimit:provider:" + provider + ":" + callType.name().toLowerCase();
        }

        String jobTypeRateKey() {
            return prefix + ":ratelimit:job:" + jobType;
        }

        String circuitOpenKey() {
            return prefix + ":circuit:open:" + provider + ":" + callType.name().toLowerCase();
        }

        String circuitFailureKey() {
            return prefix + ":circuit:fail:" + provider + ":" + callType.name().toLowerCase();
        }

        String globalDailyBudgetKey(String day) {
            return prefix + ":budget:global:" + day + ":" + callType.name().toLowerCase();
        }

        String userDailyBudgetKey(String day) {
            return prefix + ":budget:user:" + userId + ":" + day + ":" + callType.name().toLowerCase();
        }
    }
}

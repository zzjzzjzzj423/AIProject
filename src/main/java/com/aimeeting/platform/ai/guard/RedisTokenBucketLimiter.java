package com.aimeeting.platform.ai.guard;

import com.aimeeting.platform.ai.config.AiGuardProperties;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
public class RedisTokenBucketLimiter {

    private static final DefaultRedisScript<List> TOKEN_BUCKET_SCRIPT = buildScript();

    private final StringRedisTemplate stringRedisTemplate;

    public RedisTokenBucketLimiter(StringRedisTemplate stringRedisTemplate) {
        this.stringRedisTemplate = stringRedisTemplate;
    }

    public RateLimitDecision tryConsume(String key, AiGuardProperties.LimitRule limitRule) {
        if (limitRule == null || !limitRule.enabled()) {
            return RateLimitDecision.allow();
        }

        long nowMillis = System.currentTimeMillis();
        long refillPeriodMillis = limitRule.getRefillSeconds() * 1000L;
        List<?> result = stringRedisTemplate.execute(
                TOKEN_BUCKET_SCRIPT,
                List.of(key),
                String.valueOf(limitRule.getCapacity()),
                String.valueOf(limitRule.getRefillTokens()),
                String.valueOf(refillPeriodMillis),
                String.valueOf(nowMillis),
                "1"
        );
        if (result == null || result.size() < 3) {
            return RateLimitDecision.deny(1000L);
        }

        long allowed = toLong(result.get(0));
        long retryAfterMillis = toLong(result.get(2));
        if (allowed == 1L) {
            return RateLimitDecision.allow();
        }
        return RateLimitDecision.deny(retryAfterMillis);
    }

    private long toLong(Object value) {
        if (value == null) {
            return 0L;
        }
        if (value instanceof Number number) {
            return number.longValue();
        }
        try {
            return Long.parseLong(String.valueOf(value));
        } catch (NumberFormatException ex) {
            return 0L;
        }
    }

    private static DefaultRedisScript<List> buildScript() {
        DefaultRedisScript<List> script = new DefaultRedisScript<>();
        script.setResultType(List.class);
        script.setScriptText("""
                local capacity = tonumber(ARGV[1])
                local refillTokens = tonumber(ARGV[2])
                local refillPeriodMs = tonumber(ARGV[3])
                local nowMs = tonumber(ARGV[4])
                local requested = tonumber(ARGV[5])

                local data = redis.call('HMGET', KEYS[1], 'tokens', 'ts')
                local tokens = tonumber(data[1])
                local ts = tonumber(data[2])

                if tokens == nil then
                  tokens = capacity
                end
                if ts == nil then
                  ts = nowMs
                end

                if nowMs > ts then
                  local delta = nowMs - ts
                  local periods = math.floor(delta / refillPeriodMs)
                  if periods > 0 then
                    tokens = math.min(capacity, tokens + periods * refillTokens)
                    ts = ts + periods * refillPeriodMs
                  end
                end

                local allowed = 0
                local retryMs = 0
                if tokens >= requested then
                  tokens = tokens - requested
                  allowed = 1
                else
                  local needed = requested - tokens
                  local periodsNeeded = math.ceil(needed / refillTokens)
                  local nextTs = ts + periodsNeeded * refillPeriodMs
                  retryMs = math.max(nextTs - nowMs, 1)
                end

                redis.call('HMSET', KEYS[1], 'tokens', tokens, 'ts', ts)
                redis.call('PEXPIRE', KEYS[1], math.max(refillPeriodMs * 4, 60000))
                return {allowed, tokens, retryMs}
                """);
        return script;
    }
}

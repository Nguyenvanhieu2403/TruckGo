package com.truckgo.common.ratelimit;

import com.truckgo.common.exception.TooManyRequestsException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Fixed-window counters in Redis (atomic INCR + PEXPIRE). Fails open when Redis is down: an infrastructure fault never
 * locks users out. Keys must not contain personal data; hash identifiers before passing them in.
 */
@Component
public class RateLimiter {
    private static final Logger log = LoggerFactory.getLogger(RateLimiter.class);
    private static final DefaultRedisScript<Long> INCREMENT = new DefaultRedisScript<>(
            "local c = redis.call('INCR', KEYS[1]) if c == 1 then redis.call('PEXPIRE', KEYS[1], ARGV[1]) end return c", Long.class);

    private final StringRedisTemplate redis;

    public RateLimiter(StringRedisTemplate redis) { this.redis = redis; }

    /** Counts one hit and throws 429 when more than {@code limit} hits happened in the window. */
    public void hit(String key, int limit, Duration window, String message) {
        if (limit <= 0) return;
        try {
            Long count = redis.execute(INCREMENT, List.of("rl:" + key), String.valueOf(window.toMillis()));
            if (count != null && count > limit) throw new TooManyRequestsException(message, retryAfter("rl:" + key, window));
        } catch (TooManyRequestsException ex) {
            throw ex;
        } catch (RuntimeException ex) {
            log.warn("Rate limiter unavailable for {}, allowing: {}", key.split(":")[0], ex.getClass().getSimpleName());
        }
    }

    /**
     * Cooldown: succeeds at most once per {@code period} for the key (SET NX PX). Throws 429 with the remaining time
     * otherwise.
     */
    public void cooldown(String key, Duration period, String message) {
        try {
            Boolean first = redis.opsForValue().setIfAbsent("cd:" + key, "1", period);
            if (Boolean.FALSE.equals(first)) throw new TooManyRequestsException(message, retryAfter("cd:" + key, period));
        } catch (TooManyRequestsException ex) {
            throw ex;
        } catch (RuntimeException ex) {
            log.warn("Cooldown store unavailable for {}, allowing: {}", key.split(":")[0], ex.getClass().getSimpleName());
        }
    }

    private long retryAfter(String key, Duration window) {
        try {
            Long ttl = redis.getExpire(key, TimeUnit.SECONDS);
            return ttl == null || ttl < 1 ? Math.max(1, window.toSeconds()) : ttl;
        } catch (RuntimeException ex) {
            return Math.max(1, window.toSeconds());
        }
    }
}

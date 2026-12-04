package com.cinepulse.common;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Atomic Redis Lua scripts for ownership-verified seat lock release and refresh token rotation.
 */
@Component
public class RedisScripts {

    public static final String COMPARE_AND_DELETE_LUA =
            "if redis.call('GET', KEYS[1]) == ARGV[1] then return redis.call('DEL', KEYS[1]) else return 0 end";

    /**
     * Atomically consumes an active refresh token hash and records a replay-detection marker.
     * KEYS[1] = auth:refresh:{hash}, KEYS[2] = auth:refresh_used:{hash}, ARGV[1] = ttlSeconds.
     * Returns uid string on success, "REPLAY:" + uid on replay, or null when unknown/expired.
     */
    public static final String CONSUME_REFRESH_FOR_ROTATION_LUA =
            """
            local uid = redis.call('GET', KEYS[1])
            if uid then
              redis.call('DEL', KEYS[1])
              redis.call('SET', KEYS[2], uid, 'EX', tonumber(ARGV[1]))
              return uid
            end
            local replayUid = redis.call('GET', KEYS[2])
            if replayUid then
              return 'REPLAY:' .. replayUid
            end
            return nil
            """;

    private final ObjectProvider<StringRedisTemplate> redisTemplateProvider;
    private final DefaultRedisScript<Long> compareAndDeleteScript;
    private final DefaultRedisScript<String> consumeRefreshScript;

    public RedisScripts(ObjectProvider<StringRedisTemplate> redisTemplateProvider) {
        this.redisTemplateProvider = redisTemplateProvider;
        this.compareAndDeleteScript = new DefaultRedisScript<>(COMPARE_AND_DELETE_LUA, Long.class);
        this.consumeRefreshScript = new DefaultRedisScript<>(CONSUME_REFRESH_FOR_ROTATION_LUA, String.class);
    }

    public boolean executeCompareAndDelete(String key, String expectedValue) {
        StringRedisTemplate template = requireTemplate();
        Long deleted = template.execute(compareAndDeleteScript, List.of(key), expectedValue);
        return deleted != null && deleted > 0L;
    }

    public String executeConsumeRefreshForRotation(String activeKey, String usedKey, long ttlSeconds) {
        StringRedisTemplate template = requireTemplate();
        return template.execute(
                consumeRefreshScript,
                List.of(activeKey, usedKey),
                String.valueOf(ttlSeconds)
        );
    }

    private StringRedisTemplate requireTemplate() {
        StringRedisTemplate template = redisTemplateProvider.getIfAvailable();
        if (template == null) {
            throw new IllegalStateException("StringRedisTemplate is not available");
        }
        return template;
    }
}

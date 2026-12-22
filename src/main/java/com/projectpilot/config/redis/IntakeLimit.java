package com.projectpilot.config.redis;

import com.projectpilot.exceptions.custom.ApiException;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

@Component
public record IntakeLimit(StringRedisTemplate redis, @Value("${pilot.messaging:false}") boolean enabled) {
    private static final DefaultRedisScript<Long> COUNT = new DefaultRedisScript<>("""
        local n = redis.call('INCR',KEYS[1])
        if n == 1 then redis.call('EXPIRE',KEYS[1],60) end
        return n
        """,Long.class);

    public void check(String hash) {
        if (!enabled) return;
        try {
            Long count = redis.execute(COUNT,List.of("pilot:intake:"+hash));
            if (count != null && count > 600) throw new ApiException(HttpStatus.TOO_MANY_REQUESTS);
        } catch (org.springframework.dao.DataAccessException ex) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE);
        }
    }
}

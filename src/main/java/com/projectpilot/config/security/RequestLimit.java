package com.projectpilot.config.security;

import jakarta.servlet.*;
import jakarta.servlet.http.*;
import java.io.IOException;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

@Component
@ConditionalOnProperty(name="pilot.messaging",havingValue="true")
public class RequestLimit extends OncePerRequestFilter {
    private final StringRedisTemplate redis;
    private static final DefaultRedisScript<Long> COUNT=new DefaultRedisScript<>(
        "local n=redis.call('INCR',KEYS[1]); if n==1 then redis.call('EXPIRE',KEYS[1],60) end; return n",Long.class);
    public RequestLimit(StringRedisTemplate redis) { this.redis=redis; }
    protected void doFilterInternal(HttpServletRequest req,HttpServletResponse res,FilterChain chain)
            throws IOException, ServletException {
        if(req.getRequestURI().startsWith("/api/")) {
            boolean login=req.getRequestURI().startsWith("/api/v1/auth/");
            try {
                String key="pilot:limit:"+login+":"+req.getRemoteAddr();
                Long n=redis.execute(COUNT,java.util.List.of(key));
                if(n!=null && n>(login?30:1200)) { res.setStatus(429); return; }
            } catch(org.springframework.dao.DataAccessException ex) { res.setStatus(503); return; }
        }
        chain.doFilter(req,res);
    }
}

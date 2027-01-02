package com.fikrie.warehub.config;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.time.Duration;

@Component
@Slf4j
@RequiredArgsConstructor
public class RateLimitFilter extends OncePerRequestFilter {

    private final StringRedisTemplate redisTemplate;

    private static final int AUTH_LIMIT_PER_MIN = 10;
    private static final int BULK_UPLOAD_LIMIT_PER_MIN = 5;
    private static final int GENERAL_LIMIT_PER_MIN = 100;
    private static final Duration RESET_WINDOW = Duration.ofMinutes(1);

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {

        // Skip CORS preflight checks
        if ("OPTIONS".equalsIgnoreCase(request.getMethod())) {
            filterChain.doFilter(request, response);
            return;
        }

        String path = request.getRequestURI();
        int limit = resolveLimit(path);
        String category = resolveCategory(path);
        String clientIdentifier = resolveClientIdentifier(request);
        String redisKey = "rate_limit:" + category + ":" + clientIdentifier;

        try {
            Long currentCount = redisTemplate.opsForValue().increment(redisKey);
            if (currentCount != null && currentCount == 1L) {
                redisTemplate.expire(redisKey, RESET_WINDOW);
            }

            long remaining = Math.max(0, limit - (currentCount != null ? currentCount : 0));
            response.setHeader("X-RateLimit-Limit", String.valueOf(limit));
            response.setHeader("X-RateLimit-Remaining", String.valueOf(remaining));

            if (currentCount != null && currentCount > limit) {
                Long ttlSeconds = redisTemplate.getExpire(redisKey);
                long retryAfter = (ttlSeconds != null && ttlSeconds > 0) ? ttlSeconds : RESET_WINDOW.toSeconds();

                log.warn("Rate limit exceeded for {} on {} (count={}, limit={})", clientIdentifier, path, currentCount, limit);
                response.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
                response.setHeader("Retry-After", String.valueOf(retryAfter));
                response.setContentType(MediaType.APPLICATION_JSON_VALUE);
                response.getWriter().write(String.format(
                        "{\"statusCode\":429,\"error\":\"Too Many Requests\",\"message\":\"Rate limit exceeded. Please try again in %d seconds.\"}",
                        retryAfter
                ));
                return;
            }
        } catch (Exception e) {
            // Fail-open: If Redis is unreachable, allow request through rather than blocking legitimate warehouse users
            log.warn("Redis rate limiter unavailable, allowing request through. Reason: {}", e.getMessage());
        }

        filterChain.doFilter(request, response);
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) throws ServletException {
        String path = request.getServletPath();
        // Skip JWT validation for SockJS handshake and WebSocket paths
        return path.startsWith("/ws");
    }


    private int resolveLimit(String path) {
        if (path.endsWith("/login") || path.endsWith("/register") || path.endsWith("/reset-password")) {
            return AUTH_LIMIT_PER_MIN;
        }
        if (path.contains("/bulk-upload")) {
            return BULK_UPLOAD_LIMIT_PER_MIN;
        }
        return GENERAL_LIMIT_PER_MIN;
    }

    private String resolveCategory(String path) {
        if (path.endsWith("/login") || path.endsWith("/register") || path.endsWith("/forgot-password") || path.endsWith("/reset-password")) {
            return "auth";
        }
        if (path.contains("/bulk-upload")) {
            return "bulk";
        }
        return "general";
    }

    private String resolveClientIdentifier(HttpServletRequest request) {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.isAuthenticated() && !"anonymousUser".equals(auth.getName())) {
            return "user:" + auth.getName();
        }
        String forwardedFor = request.getHeader("X-Forwarded-For");
        if (forwardedFor != null && !forwardedFor.isBlank()) {
            return "ip:" + forwardedFor.split(",")[0].trim();
        }
        return "ip:" + request.getRemoteAddr();
    }
}

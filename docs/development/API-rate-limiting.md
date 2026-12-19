<div align="center">

# API Rate Limiting & Redis Filter Architecture Guide
**How WareHub Protects Auth, Bulk Upload, and General Endpoints Using Redis Atomic Counters**

</div>

---

## Table of Contents
* [1. Introduction: What Is API Rate Limiting & Why WareHub Uses It](#1-introduction-what-is-api-rate-limiting--why-warehub-uses-it)
* [2. Real-Life Analogy: The Warehouse Security Turnstile](#2-real-life-analogy-the-warehouse-security-turnstile)
* [3. Understanding How RateLimitFilter Works](#3-understanding-how-ratelimitfilter-works)
* [4. Writing RateLimitFilter.java (Step-by-Step Breakdown)](#4-writing-ratelimitfilterjava-step-by-step-breakdown)
    * [1. Class constructor](#1-class-constructor)
    * [2. Rate Limit Constants & Time Window](#2-rate-limit-constants--time-window)
    * [3. doFilterInternal() Step-by-Step Execution](#3-dofilterinternal-step-by-step-execution)
* [5. Registering RateLimitFilter in SecurityConfig.java](#5-registering-ratelimitfilter-in-securityconfigjava)
    * [1. Class constructor](#1-class-constructor-1)
    * [2. Inside securityFilterChain(HttpSecurity httpSecurity) method](#2-inside-securityfilterchainhttpsecurity-httpsecurity-method)
* [6. Automated CI/CD Smoke Verification Script](#6-automated-cicd-smoke-verification-script)

---

## 1. Introduction: What Is API Rate Limiting & Why WareHub Uses It

**API Rate Limiting** is a defensive traffic-control mechanism that restricts how many `HTTP` requests a single user or IP address can send to your backend within a specific time window (for example, 10 requests per minute).

When a client exceeds that threshold, the server immediately rejects extra requests with **`HTTP 429 Too Many Requests`** and tells them how many seconds to wait (`Retry-After`) before trying again.

### Why Rate Limiting Is Implemented in This Project
1. **Preventing Brute-Force Password Attacks (`auth` bucket — 10 req/min):**
    * Without rate limiting on `/login` and `/reset-password`, an attacker could write a script to guess thousands of passwords per second. Capping unauthenticated auth endpoints to **10 requests per minute per IP** stops automated credential-stuffing attacks immediately.
2. **Protecting Server Memory & Database Locks During Bulk Imports (`bulk` bucket — 5 req/min):**
    * Endpoints like `/inbound/register-inbound/bulk-upload` parse Excel spreadsheets with Apache POI and lock multiple `Inventory` rows in PostgreSQL. Limiting bulk uploads to **5 requests per minute per user** prevents accidental double-clicks or malicious scripts from exhausting server RAM.
3. **Preventing General API Scraping & Accidental Loops (`general` bucket — 100 req/min):**
    * Protects standard read/write endpoints (such as `GET /inventory/get-all-inventory`) from runaway frontend `useEffect` loops or aggressive scraping while allowing normal warehouse floor workers plenty of headroom.
4. **Distributed Consistency via Redis:**
    * Because counters are stored in **Redis** (`StringRedisTemplate`) instead of local JVM memory, rate limits stay accurate even if you scale WareHub across multiple Docker containers.

---

## 2. Real-Life Analogy: The Warehouse Security Turnstile

Imagine a busy warehouse entrance with three separate security lanes:

* **Lane 1 — Visitor Registration Desk (`auth` bucket: max 10 people/min):**
  Anyone without a badge who tries to guess a passcode at the front desk gets 10 tries per minute. On the 11th try, the turnstile locks (`429 Too Many Requests`) and displays a countdown timer (`Retry-After: 45 seconds`).
* **Lane 2 — Freight Loading Bay (`bulk` bucket: max 5 trucks/min):**
  Unloading a 1,000-box pallet takes heavy forklift resources. Even if a driver has a valid badge, the loading bay only accepts 5 bulk shipments per minute so the warehouse floor doesn't jam up.
* **Lane 3 — General Floor Access (`general` bucket: max 100 scans/min):**
  Workers scanning items and checking stock move quickly through the main turnstile. Even if someone outside gets locked out of the Visitor Desk (`auth`), workers inside Lane 3 (`general`) are completely unaffected because each lane tracks its own counter!

---

## 3. Understanding How `RateLimitFilter` Works

Instead of adding extra third-party rate-limiting libraries that might conflict with Spring Boot `4.0.3`, WareHub builds a clean servlet filter extending Spring's **`OncePerRequestFilter`** and uses Redis's atomic **`INCR` (`increment`)** and **`EXPIRE`** commands:

```text
Incoming HTTP Request
       │
       ▼
1. JwtFilter runs first ──► Authenticates valid JWT & sets SecurityContextHolder
       │
       ▼
2. RateLimitFilter runs second:
   ├─► Skip if OPTIONS preflight
   ├─► Determine bucket category ("auth", "bulk", or "general") & limit
   ├─► Identify client ("user:John" if logged in, or "ip:192.168.1.50" if guest)
   ├─► Build Redis key: "rate_limit:auth:ip:192.168.1.50"
   ├─► Atomically increment counter in Redis (INCR)
   │     └─► If count == 1, set 60-second expiration timer (EXPIRE)
   ├─► Attach headers: X-RateLimit-Limit & X-RateLimit-Remaining
   └─► If count > limit ──► Stop request & return HTTP 429 JSON + Retry-After header
```

---

## 4. Writing `RateLimitFilter.java` (Step-by-Step Breakdown)

### 1. Class constructor

   * `RateLimitFilter` class work almost the same as `JwtFilter`. It will be passed to `addFilterAfter` method inside `securityFilterChain` method.
   * Since `addFilterBefore` ask for `Filter` object as the passing argument, `RateLimitFilter` will need to extend `OncePerRequestFilter` when creating the class.
   * For this class constructor, it should look something like this:
   ```java
    @Component
    @Slf4j
    @RequiredArgsConstructor
    public class RateLimitFilter extends OncePerRequestFilter {
    
        private final StringRedisTemplate redisTemplate;
   ```
   * **`@Component`**: Registers `RateLimitFilter` as a Spring bean so `SecurityConfig` can inject it into the security filter chain.
   * **`extends OncePerRequestFilter`**: Guarantees this filter executes exactly once per HTTP request.
   * `StringRedisTemplate` is Spring Data Redis's specialized helper for working with plain `String` keys and integer counters (`INCR` / `EXPIRE`) without JSON `@class` metadata overhead.

---

### 2. Rate Limit Constants & Time Window

   * You will need to set a constant value for your
     * allowed attempt per reset window
     * bulk upload attempt per reset window
     * general limit attempt per reset window
     * duration before a reset happen. Also called the reset window. The value is in minutes.
   * Code example: 
   ```java
        private static final int AUTH_LIMIT_PER_MIN = 10;
        private static final int BULK_UPLOAD_LIMIT_PER_MIN = 5;
        private static final int GENERAL_LIMIT_PER_MIN = 100;
        private static final Duration RESET_WINDOW = Duration.ofMinutes(1);
   ```

---

### 3. `doFilterInternal()` Step-by-Step Execution

   * **Skip `OPTIONS` Preflight & Missing Redis:**
     * Whenever a browser try to send a HTTP Request, it will send an `OPTIONS` CORS preflight checks first.
     * So, you shouldn't include this preflight checks before real requests. Skipping them ensures preflight checks never waste a user's rate-limit quota.
     * Code example:   
       ```java
       if ("OPTIONS".equalsIgnoreCase(request.getMethod())) {
           filterChain.doFilter(request, response);
           return;
       }
       ```

   * **Build the Redis Key:**
     * You will need to process the request's attempt, which url is attempted and from which authentication.
     * To do that, do it phase by phase. First get the requested endpoint. you can do that by calling the `getRequestURI()` method from your `HttpServletRequest`.
     * From the endpoint that you get, you can assign the maximum limit based on the constant value you set earlier.
     * Based on the url that you got earlier, you can also determine what action is the user trying to do.(login/upload/general)
     * Next, you need to get the identifier. This information is needed to set the redis key after this.
     * **Things to consider when getting the identifier**:
       * Reads `SecurityContextHolder.getContext().getAuthentication()`. Because you will set `RateLimitFilter` to run after `JwtFilter`, logged-in users are tracked by their unique username—meaning 20 warehouse workers sharing the same office Wi-Fi IP won't accidentally block each other!
       * Checks the `X-Forwarded-For` header first for unauthenticated guests (so Nginx reverse-proxy deployments read the real client IP rather than Nginx's internal Docker IP), falling back to `request.getRemoteAddr()`.
     * Finally, build the redis key using all the information that you have gathered earlier.
     * redis is actually a combination of prefix (`rate_limit`), the category (`auth`, `bulk`, `general`), and the client ID (`user:BulkManager` or `ip:127.0.0.1`)—for example: `"rate_limit:auth:ip:127.0.0.1"`.
     * Code example:
       ```java
        String path = request.getRequestURI();
        int limit = resolveLimit(path);
        String category = resolveCategory(path);
        String clientIdentifier = resolveClientIdentifier(request);
        String redisKey = "rate_limit:" + category + ":" + clientIdentifier;
    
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
            if (path.endsWith("/login") || path.endsWith("/register") || path.endsWith("/reset-password")) {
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
       ```
   * **Atomically Increment(counter that count the request attempt) and setting the reset window:**
     * When a user sends their first request in a fresh minute, Redis creates the key (`"rate_limit:auth:ip:127.0.0.1"`) and sets its value to 1.
     * At that exact moment, the key has no expiration timer (it would live forever in RAM unless we attach one).
     * So, you will need to do some manipulation from the original way.
     * First, get the request's attempt count using `redisTemplate` to know the amount of attempt done by the request.
     * You will need to use `RedisTemplate` to call `.opsForValue()` method. `opsForValue()` is a method in `RedisTemplate` object that gives you access to basic key-value operations. It returns a `ValueOperations` helper object used to read, write, and update simple single values.
     * Then you will need to call `.increment()` method with the `redisKey` as a passing argument. This function `atomically` increases the numeric value stored at `redisKey` in Redis by 1 (backing onto Redis's INCR behavior) and returns the new Long count.
     * Assign the result from that method to a variable type `Long` object because in Redis, `INCR` returns a Long (1, 2, 3...), which is wrapped as an object (Long) in Java.
     * If `redisKey` doesn't exist yet, Redis initializes it to 0 before incrementing, so the first call returns 1. This works just like the default(returning 1).
     * If it is the 2nd/3rd/4th try, the variable should be able to get the value(the amount of attempt done by the request).
     * When that variable is `1L`, you know for a fact that the request has started. So, you will need to start the reset_window.
     * Beside checking the variable value, you need to check if that variable is `null` to prevent a `NullPointerException` if Redis is running in a pipeline/transaction mode where `increment()` returns `null`.
     * When both condition is met, you set it using `RedisTemplate` `.expire()` method. Send the `redisKey` and the constant reset window variable as the passing argument.
     * Code example:
      ```java
        Long currentCount = redisTemplate.opsForValue().increment(redisKey);
       if (currentCount != null && currentCount == 1L) {
           redisTemplate.expire(redisKey, RESET_WINDOW);
       }
      ```

   * **Set Standard Rate-Limit Headers:**
     * After you've start the reset window, you need to count how many try is remaining.
     * You deduct the value inside variable that you use to store amount tried from limit. Then you use `Math` `.max()` method to do comparison between 0 and the result from the deduction value. The method will return which number is larger.
     * Every time after you do the comparison, you need to follow up with setting the header. You will need to set the header with `X-RateLimit-Limit` with the exact try allowed.
     * Besides that, you also need to set the header with `X-RateLimit-Remaining` with the amount of try remaining.
     * `X-RateLimit-Limit` & `X-RateLimit-Remaining` is the Industry-standard HTTP headers so frontend clients or API consumers can see their current quota.
     * Code example:
     ```java
       long remaining = Math.max(0, limit - (currentCount != null ? currentCount : 0));
       response.setHeader("X-RateLimit-Limit", String.valueOf(limit));
       response.setHeader("X-RateLimit-Remaining", String.valueOf(remaining));
     ```
   * **Check total attempt and block if exceeded (`HTTP 429`):**
     * You need to check if the variable that store the amount of attempt has exceeds the limit allowed.
     * If it has exceeds, get the amount of time remaining from the reset window that you have set earlier.
     * Use `RedisTamplate` to call `.getExpire` with the `redisKey` as the passing argument. This method returns the remaining time-to-live (TTL) for redisKey in seconds as a Long.
     * Get the amount of time remaining as well. If it is `null` or less than 0, it should be set back to the constant reset windows that was written before. Put the value to a variable.
     * Set the response `status`,`header`,`contentType` and write `text` to the body if you have a message to be processed by the front-end.
     * For status, set the status with `HttpStatus.TOO_MANY_REQUESTS.value()`.
     * For header, set the header with `Retry-After` followed by the variable that you use to store the time remaining.
     * For content type, set the content type with `MediaType.APPLICATION_JSON_VALUE`.
     * For writing to the text body. You need to call `.getWriter()` method followed by `.write()`. Then write the message that you want.
     * Use `.getWriter()` strictly for text formats like `JSON`, `HTML`, or plain text. For binary data (such as images, PDFs, or Excel files), use `response.getOutputStream()` instead.
     * **Things to remember**:
       * Set headers and encoding first. Always call `setContentType()`, `setCharacterEncoding()`, and `setStatus()` before calling `getWriter()`. Once you call `getWriter()`, the character encoding is locked in.
       * Cannot mix streams. Calling both `getWriter()` and `getOutputStream()` on the same response throws an `IllegalStateException`.
     * Make sure to make a `return` call after finish setting the `response`.
     * Early return on `currentCount > limit` will stop the filter chain immediately (never calling `filterChain.doFilter(...)`).
     * Code example:
     ```java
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
     ```
   * **Fail-Open Exception Handling(Graceful Degradation):**
     * You will need to handle the exception when you catch one. Then do whatever logic that you want after catching the exception.
     * Just like `RedisConfig.errorHandler()`, if the Redis container ever goes offline, `RateLimitFilter` logs a warning and fails open—allowing legitimate warehouse workers to keep working instead of locking everyone out with 500 errors.
     * Code example:
   ```java
       } catch (Exception e) {
       log.warn("Redis rate limiter unavailable, allowing request through. Reason: {}", e.getMessage());
       }
   ```
   * **Continue the filter**:
     * Finish the filter by passes the incoming HTTP request and response along to the next filter in the chain—or directly to your controller if there are no filters left.
     * Call the `.doFilter()` method from `filterChain` and pass `request` and `response` as the passing argument.
     * Code example:
     ```java
         filterChain.doFilter(request, response);
     ```

---

## 5. Registering RateLimitFilter in SecurityConfig.java

### 1. Class constructor
   * In `SecurityConfig.java`, inject `RateLimitFilter` via constructor injection and register it immediately after `JwtFilter`
    Code example:
     ```java
      @Configuration
      @EnableWebSecurity
      @EnableMethodSecurity
      @RequiredArgsConstructor
      public class SecurityConfig {
          private final JwtFilter jwtFilter;
          private final RateLimitFilter rateLimitFilter;
     ```

### 2. Inside securityFilterChain(HttpSecurity httpSecurity) method
   * Call `.addFilterAfter()` method after `addFilterBefore`. Pass `rateLimitFilter` and the previous filter(`JwtFilter.class`) as the passing argument.
   * Code example:
   ```java
    .addFilterBefore(jwtFilter, UsernamePasswordAuthenticationFilter.class)
    .addFilterAfter(rateLimitFilter, JwtFilter.class)   
   ```
   * Why Filter Order Matters Here:
     1. JwtFilter runs first: Validates the Bearer token and populates SecurityContextHolder with the logged-in user's identity.
     2. RateLimitFilter runs second: Sees the authenticated username in SecurityContextHolder for protected routes (tracking per-user quotas), while tracking unauthenticated /login attempts by IP address.

## 6. Automated CI/CD Smoke Verification Script

To verify rate limiting automatically after deployments or inside CI/CD pipelines, WareHub includes verification scripts inside the root scripts/ directory:
   * scripts/verify-rate-limit.sh (for Linux CI/CD runners such as GitHub Actions)
   * scripts/verify-rate-limit.ps1 (for Windows PowerShell environments)

Both scripts send 11 rapid POST /login requests using a dedicated test IP in X-Forwarded-For (so your own IP is never locked out), assert that attempts 1–10 are not rate-limited, and fail the pipeline (exit 1) if attempt 11 does not return HTTP 429 Too Many Requests.
<div align="center">

# Spring Security & JWT Authentication Guide
**How WareHub Secures Endpoints, Connects `Users` to `UserDetails`, and Validates `JWT Tokens`**

</div>

---

## Table of Contents
* [1. The Real-Life Analogy: Airport Security & Boarding Passes](#1-the-real-life-analogy-airport-security--boarding-passes)
* [2. How Users, UserDetails, and UserPrinciple Connect](#2-how-users-userdetails-and-userprinciple-connect)
* [3. What, Why, and How JWT Is Implemented](#3-what-why-and-how-jwt-is-implemented)
* [4. SecurityConfig.java Line-by-Line Breakdown](#4-securityconfigjava-line-by-line-breakdown)
   * [1. securityFilterChain](#1-securityfilterchain)
   * [2. AuthenticationProvider](#2-authenticationprovider)
   * [3. AuthenticationManager](#3-authenticationmanager)
   * [4. CorsConfigurationSource](#4-corsconfigurationsource)
* [5. JwtFilter.java](#5-jwtfilterjava)
* [6. JwtService.java](#6-jwtservice)

---

## 1. The Real-Life Analogy: Airport Security & Boarding Passes

To understand how all 6 security files work together, imagine an **International Airport**:

* **`Users.java` (Your Passport in the Government Database):** The raw record stored in MySQL containing your name, encrypted password, department, and role (`ADMIN`, `MANAGER`, or `USER`).
* **`UserDetails` (The Standard Airport ID Format):** Spring Security does not know what your custom `Users` table looks like—it only understands its own universal interface called `UserDetails`.
* **`UserPrinciple.java` (The Translator / Adapter):** Wraps your `Users` passport inside a plastic sleeve shaped like a standard `UserDetails` ID so Spring Security can read your username, password, and role (`GrantedAuthority`).
* **`MyUserDetailService.java` (The Immigration Officer):** Looks up your username in MySQL (`userRepo.findByUsername`) and hands Spring Security a translated `UserPrinciple` ID card.
* **`JwtService.java` (The Ticket Printing & UV Scanner Machine):** Prints a digitally signed, tamper-proof **Boarding Pass (JWT Token)** when you log in, and uses a secret UV key (`getKey()`) to verify that incoming boarding passes aren't fake or expired.
* **`JwtFilter.java` (The Gate Agent):** Stands at every gate (`OncePerRequestFilter`), checks the `Authorization: Bearer <token>` header on every single request, and logs you into the current flight (`SecurityContextHolder`) if your boarding pass is valid.
* **`SecurityConfig.java` (The Airport Master Security Rulebook):** Defines which gates are open to the public (`/login`, `/register`), which gates require a `MANAGER` or `ADMIN` badge (`/inventory/**`, `/admin/**`), and disables old-school sessions (`STATELESS`).

---

## 2. How `Users`, `UserDetails`, and `UserPrinciple` Connect

### Why `UserPrinciple` Is Needed
Spring Security is a generic framework—it has no idea whether your database table is named `users`, `accounts`, or `employees`, or whether your column is called `role` or `permission_level`. Therefore, Spring Security requires every user object to implement its built-in **`UserDetails`** interface.

Instead of cluttering your database `@Entity` (`Users.java`) with security methods, we use the **Adapter Pattern** via `UserPrinciple.java`:

```text
MySQL (`users` table) ──► Users.java (Database Entity)
                              │  wrapped inside
                              ▼
                        UserPrinciple.java (implements UserDetails)
                              │  returned by
                              ▼
                        MyUserDetailService.java ──► Spring Security & JwtFilter
```

### Line-by-Line Breakdown (`Users.java`, `UserPrinciple.java`, `MyUserDetailService.java`)

1. **`Users.java` (The Database Entity)**:
    * `@Entity` and `@Table(name = "users", ...)` map this Java class to the `users` table in MySQL with unique constraints on `id` and `username`.
    * Stores `username`, `password` (BCrypt hashed), `firstName`, `lastName`, `department`, `role` (`"ADMIN"`, `"MANAGER"`, `"USER"`), and `email`.

2. **`UserPrinciple.java` (The `UserDetails` Adapter)**:
    * `public class UserPrinciple implements UserDetails`: Promises Java that this class provides the exact methods Spring Security expects.
    * `private Users user;` & `public UserPrinciple(Users user)`: Holds your database `Users` entity inside it.
    * `getAuthorities()`: Converts your plain string `user.getRole()` (e.g., `"MANAGER"`) into `List.of(new SimpleGrantedAuthority(user.getRole()))` so Spring Security's `.hasAuthority("MANAGER")` rules can read it.
    * `getPassword()` & `getUsername()`: Delegates directly to `user.getPassword()` and `user.getUsername()`.

3. **`MyUserDetailService.java` (The Database Lookup Bridge)**:
    * Implements `UserDetailsService` and overrides `loadUserByUsername(String username)`.
    * Calls `userRepo.findByUsername(username)` in MySQL. If found, wraps it in `new UserPrinciple(user)`; otherwise throws `UsernameNotFoundException("User not found")`.
    * **Why both `SecurityConfig` and `JwtFilter` need this:** During `/login`, `DaoAuthenticationProvider` uses it to verify your password; on every subsequent API request, `JwtFilter` uses it to load your fresh roles (`UserDetails`) and verify your JWT token.

---

## 3. What, Why, and How JWT Is Implemented

### What Is a JWT (JSON Web Token)?
A JWT is a compact, URL-safe string divided into three parts separated by dots (`Header.Payload.Signature`):
1. **Header:** Algorithm used (`HMAC-SHA256`).
2. **Payload (Claims):** Data inside the token—such as `sub` (username), `iat` (issued-at time), and `exp` (expiration time). *(Note: Anyone can decode the payload, so never put passwords inside a JWT!)*
3. **Signature:** A cryptographic stamp created using your server's private `secretKey`. If a hacker changes `"USER"` or `"John"` to `"ADMIN"` in the payload, the signature breaks and `JwtService` immediately rejects it.

### Why WareHub Uses JWT Instead of Server Sessions
* **Stateless Scalability:** Traditional sessions store login state in server RAM. With `SessionCreationPolicy.STATELESS`, the server stores **nothing** in memory—the React frontend sends the JWT in the `Authorization: Bearer <token>` header on every request, making it ready for Docker containers, load balancers, and mobile QR scanners.

---

## 4. `SecurityConfig.java` Line-by-Line Breakdown

`SecurityConfig.java` is the central security configuration for the entire application:

Before writing the SecurityConfig file, you need to know how to implement the security inside your application. I will write this guide in according to my point of view, how my application security is needed.
You can apply or adjust based on how you want your security to be.

### For the top of the class :

```java
   @Configuration
   @EnableWebSecurity
   @EnableMethodSecurity
   @RequiredArgsConstructor
   public class SecurityConfig {
```
   * **`@Configuration`**: Marks this class as a Spring configuration source containing `@Bean` definitions. You will need this because this is telling Spring that there are some configuration in here that will overwrite the default Spring Security.
   * **`@EnableWebSecurity`**: Activates Spring Security's web filter chain. Include this if you want to apply your own filter chain. By default, Spring already have its own filtering, coming from `OncePerRequestFilter` class. It's called `doFilter(ServletRequest request, ServletResponse response, FilterChain filterChain)`. If you want to implement your own filtering, you need to create a class that extend `OncePerRequestFilter` and then implement your own filtering.
   * **`@EnableMethodSecurity`**: Turns on method-level security annotations like `@PreAuthorize` (allowing object-level checks such as preventing John from viewing Jane's profile). If you want to set some `@PreAuthorize` restriction on your controller. you need to have this. Some `@PreAuthorize` example is `@PreAuthorize("#requestUsername == authentication.principal.username or hasAnyAuthority('MANAGER', 'ADMIN')")`.
   * **`@RequiredArgsConstructor`**: This is optional. By using this, you don't need to write the constructor and inject `userDetailService` and `jwtFilter` like this: 
     ```java
        public SecurityConfig(JwtFilter jwtFilter) {
         this.jwtFilter = jwtFilter;
        } 
     ```
   * Lombok will automatically generate a constructor to inject `userDetailsService` and `jwtFilter`. It helps to simplify the code

### What are the method that you should write in this file?

#### 1. securityFilterChain
First and foremost is the filtering. To apply our own filtering, we need to know that Spring follow all the filtering in according to what is written inside SecurityFilterChain.
```java
   @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity httpSecurity) throws Exception{
        return httpSecurity
                .csrf(customizer -> customizer.disable())
                .authorizeHttpRequests(request -> request
                        .requestMatchers(HttpMethod.OPTIONS, "/**").permitAll()
                        .requestMatchers("/error").permitAll()
                        .requestMatchers("/register", "/login", "/reset-password").permitAll()
                        .requestMatchers("/admin/**").hasAuthority("ADMIN")
                        .requestMatchers("/manager/**").hasAnyAuthority("MANAGER", "ADMIN")
                        .anyRequest().authenticated())
                .httpBasic(httpBasic -> httpBasic.disable())
                .formLogin(httpSecurityFormLoginConfigurer -> httpSecurityFormLoginConfigurer.disable())
                .cors(Customizer.withDefaults())
                .sessionManagement(session->session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .addFilterBefore(jwtFilter, UsernamePasswordAuthenticationFilter.class)
                .build();
    }
```

Inside `securityFilterChain(HttpSecurity httpSecurity)`:
1. `.csrf(customizer -> customizer.disable())`: Disables `Cross Site Request Forgery(CSRF)` protection because our API is stateless and uses `Authorization` headers rather than browser session cookies.
2. `.authorizeHttpRequests(request -> request ...)`: Evaluates URL rules from **top to bottom** (first match wins). So make sure the top is the highest priority.
   1. `.requestMatchers(HttpMethod.OPTIONS, "/**").permitAll()`: Allows browser `CORS` preflight `OPTIONS` checks before sending `JSON` requests.
      * What does this really do: Because React and Spring Boot run on different ports (different origins), web browsers enforce a strict security rule called `CORS (Cross-Origin Resource Sharing)`:
        1. The Knock (`OPTIONS` Preflight Request): Before sending your actual `JSON` data or `JWT` token, the browser automatically sends a tiny, empty test request using the `HTTP` method `OPTIONS`. It does not attach your `Authorization: Bearer <token>` header to this test knock—it is just asking: "Hey `localhost:8080`, does `localhost:5173` have permission to send `POST` requests with `Authorization` headers?"
      * Why `.requestMatchers(HttpMethod.OPTIONS, "/**").permitAll()` is required:
        1. Because the browser's `OPTIONS` knock carries no `JWT` token, Spring Security would normally block it with `401 Unauthorized` or `403 Forbidden` before it ever reaches your `CORS` rules!
        2. Adding `.requestMatchers(HttpMethod.OPTIONS, "/**").permitAll()` tells Spring Security: "Let every `OPTIONS` preflight check through without asking for a `JWT` token so our `CORS` configuration can reply 'Yes, localhost:5173 is allowed!'"
        3. The Real Request (`POST` / `PUT` / `DELETE`): Once the browser gets `200 OK` back from that `OPTIONS` check, it immediately sends your actual request with the `Authorization: Bearer <token>` header—which Spring Security then checks against your normal role rules (`ADMIN`, `MANAGER`, `USER`).
3. `.requestMatchers("/error").permitAll()`: Prevents Spring Boot's internal `/error` dispatch from turning `404`/`400` errors into `403 Forbidden`.
4. `.requestMatchers("/register", "/login", "/reset-password").permitAll()`: Public authentication endpoints accessible without a token. You can put whatever public endpoints here. `/register`, `/login` and `/reset-password` is just an example from this app. It can be anything like `/home`, `contact-us`, etc.
5. `.requestMatchers("/admin/**").hasAuthority("ADMIN")`: Restricted strictly to `ADMIN`.
6. `.requestMatchers("/manager/**").hasAnyAuthority("MANAGER", "ADMIN")`: Accessible to `MANAGER` and `ADMIN`. Watch carefully between `hasAuthority` and `hasAnyAuthority`.
7. `.anyRequest().authenticated()`: Safety net—any other URL not listed above requires a valid login.
8. `.httpBasic(...disable())` & `.formLogin(...disable())`: Disables Spring's default HTML login page and browser basic-auth popups since React handles the login UI.
9. `.cors(Customizer.withDefaults())`: 
   * Tells Spring Security to use its default `CORS` setup, which automatically searches your `@Configuration` class for a `@Bean` named `corsConfigurationSource()` (your CorsConfigurationSource bean at the bottom of SecurityConfig.java).
   * If you didn't define a `CorsConfigurationSource` bean: `Customizer.withDefaults()` falls back to Spring MVC's `@CrossOrigin` annotations on your controllers.
   * Here is a simpler explanation to understand the implementation:

| With `.cors(Customizer.withDefaults())` + `corsConfigurationSource()`                                                                                                                                | Without `.cors(Customizer.withDefaults())` in SecurityConfig                                                                                                                                                                                                                                                                         |
|:-----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|:-------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| *One global rule for the whole app: You define your allowed origins, HTTP methods (`GET`, `POST`, `PUT`, `DELETE`, `OPTIONS`), and `Authorization` headers once inside `corsConfigurationSource()`.* | *Spring Security's CORS filter is turned off.*                                                                                                                                                                                                                                                                                       |
| *Zero `@CrossOrigin` annotations needed: Every controller automatically inherits those exact `CORS` rules.*                                                                                          | *You would have to annotate every single controller class (or method) with `@CrossOrigin(origins = "http://localhost:5173")` manually.*                                                                                                                                                                                              |
| *Runs inside Spring Security's filter chain: `CorsFilter` handles browser `OPTIONS` preflight requests early and cleanly before any controller logic runs.*                                          | **The Trap**: Even if you put `@CrossOrigin` on every controller, Spring Security intercepts requests before they ever reach your controllers. Without `.cors(Customizer.withDefaults())` in `SecurityFilterChain`, Spring Security blocks the browser's `OPTIONS` preflight check before `@CrossOrigin` ever gets a chance to run!* |

10. `.sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))`: Tells Spring Security never to create HTTP sessions—every request must authenticate via JWT.
11. `.addFilterBefore(jwtFilter, UsernamePasswordAuthenticationFilter.class)`: Places our custom `JwtFilter` **ahead** of Spring's standard username/password filter so JWT tokens are checked first on every request.

#### 2. AuthenticationProvider
* One core part of Security Spring is authentication. To apply this authentication, use `AuthenticationProvider`.
* Because `AuthenticationProvider` is an interface, it cannot be instantiated directly. So, you need to create a `@Bean` using a concrete implementation class that Spring can initialize and manage.
* Create a function called `authenticationProvider` that accept `UserDetailsService` and `PasswordEncoder` as the passing argument. Don't forget to put `@Bean` annotation on top of this function to declare this as a `@Bean`.
* To do this, you use a Data Access Object provider called `daoAuthenticationProvider`, passing in the `UserDetailsService`(for this app, it's called MyUserDetailsService) so it knows where to fetch the user's record from the database during authentication.
* While configuring `DaoAuthenticationProvider`, you also attach `PasswordEncoder` so it hashes the incoming login password with BCrypt and safely compares it against the encrypted password stored in the database.
* Why did I write private `UserDetailsService` instead of `MyUserDetailService`?
    * Spring scans your project for a `@Service` or `@Bean` that implements `UserDetailsService`:
    * It finds `MyUserDetailService` (`public class MyUserDetailService implements UserDetailsService`).
    * Because there is only one implementation of `UserDetailsService` in your project, Spring automatically passes your `MyUserDetailService` object into `SecurityConfig`'s constructor (generated by `@RequiredArgsConstructor`).
* Why coding to the interface (`UserDetailsService`) is good practice:
    * Loose Coupling: `SecurityConfig` doesn't need to care which class fetches the user—only that it obeys the `UserDetailsService` contract. If you ever rename `MyUserDetailService` or swap it for an `LDAP/OAuth` user service later, `SecurityConfig` doesn't need to change a single line.

* Your final code will look something like this :\
   ```java
       
       @Bean
       public PasswordEncoder passwordEncoder() {
         return new BCryptPasswordEncoder(12);
       }
       
       @Bean
       public AuthenticationProvider authenticationProvider(UserDetailsService userDetailsService, PasswordEncoder passwordEncoder) {
           DaoAuthenticationProvider provider = new DaoAuthenticationProvider(userDetailsService);
           provider.setPasswordEncoder(passwordEncoder);
           return provider;
       }
   ```
#### 3. AuthenticationManager
* Another part of authentication that is needed to implement the authentication is the `AuthenticationManager`.
* Just like `AuthenticationProvider`, `AuthenticationManager` is an interface. It cannot be instantiated directly. So, you need to create a `@Bean` using a concrete implementation class that Spring can initialize and manage.
* `AuthenticationManager` should receive an `AuthenticationConfiguration` and this `AuthenticationConfiguration` will have the method to get `AuthenticationManager`.
* Your final code will look something like this:
   ```java
      @Bean
          public AuthenticationManager authenticationManager(AuthenticationConfiguration authenticationConfiguration) throws Exception {
              return authenticationConfiguration.getAuthenticationManager();
          }
   ```
#### 4. CorsConfigurationSource
* Cors configuration is all about setting cross-origin rules(which website, methods and headers can talk to the backend)
* To do this configuration, you will need `CorsConfiguration` and `UrlBasedCorsConfigurationSource`
* For `CorsConfiguration`, you will need to set some properties:
  1. `setAllowedOrigins(Arrays.asList(allowedOrigins.split(",")))`:
      • Function: Whitelists which frontend URLs are permitted to call your API.
      • Why .split(",") is used: If you have multiple frontends (e.g., `http://localhost:5173,https://example.com` in your `.env` or `docker-compose.yml`), `.split(",")` turns that comma-separated string into a Java `List` so both are allowed while blocking unknown/malicious websites.
  2. `configuration.setAllowedMethods(Arrays.asList("GET", "POST", "PUT", "DELETE", "OPTIONS"))`:
      • Function: Specifies which `HTTP` actions the frontend is allowed to perform (`GET` to read, `POST` to create, `PUT` to update, `DELETE` to remove).
      • Why `"OPTIONS"` is required: Browsers automatically send an invisible `OPTIONS` "preflight" check before sending `JSON` or `Authorization` headers; without `"OPTIONS"` in this list, browsers block your requests before they even start.
  3. `configuration.setAllowedHeaders(Arrays.asList("Authorization", "Content-Type", "Cache-Control"))`:
      • Function: Lists which `HTTP` request headers the frontend is allowed to send to Spring Boot.
      • Why each matters: "`Authorization`" lets React send your `Bearer <JWT> token`, "Content-Type" lets it send `application`/`json` or `multipart`/`form-data`, and "Cache-Control" lets `Axios`/`browsers` send cache directives without being blocked.
  4. `configuration.setExposedHeaders(Arrays.asList("Authorization"))`:
      • Function: Controls which response headers React's JavaScript code (axios) is allowed to read back from Spring Boot's response.
      • Why it's needed: By default, browsers hide custom response headers from JavaScript. Exposing "`Authorization`" allows your frontend to read a refreshed `JWT` if your backend ever returns a new token in the response header.
  5. `configuration.setAllowCredentials(true)`
      • Function: Tells the browser it is safe to include credentials (such as `Authorization` headers or `HTTP-only` cookies) in cross-origin requests.
      • Important side effect: When allowCredentials is true, browsers forbid using a wildcard ("*") in `setAllowedOrigins`—which is why explicitly listing your origin URLs in step 1 is required.
* For `UrlBasedCorsConfigurationSource`, there is only one properties to set:
  1. `source.registerCorsConfiguration("/**", configuration)`:
     * Function : attaches your `CorsConfiguration` object you just build to those matched `URL`'s
     * Why did I put `/**`?: A single asterisk (`/*`) only matches one folder deep (like `/login`), whereas double asterisks (`/**`) match all paths and sub-paths recursively (`/login`, `/inventory/all`, `/inbound/register`).
* ***Some additional information to consider:***
  * `UrlBasedCorsConfigurationSource` allows you to assign different `CORS` rules to different API groups if you ever need to (for example, `source.registerCorsConfiguration("/public/**"`, `publicConfig`) and `source.registerCorsConfiguration("/admin/**", strictAdminConfig)`). Using "`/**`" simply applies one uniform CORS policy across your entire backend.
* After setting all these value, your final code will look something like this:
   ```java
       @Bean
       public CorsConfigurationSource corsConfigurationSource() {
           CorsConfiguration configuration = new CorsConfiguration();
   
           // Splits by comma in case you pass multiple origins in your docker-compose file
           configuration.setAllowedOrigins(Arrays.asList(allowedOrigins.split(",")));
           configuration.setAllowedMethods(Arrays.asList("GET", "POST", "PUT", "DELETE", "OPTIONS"));
           configuration.setAllowedHeaders(Arrays.asList("Authorization", "Content-Type", "Cache-Control"));
           configuration.setExposedHeaders(Arrays.asList("Authorization"));
           configuration.setAllowCredentials(true);
   
           UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
           source.registerCorsConfiguration("/**", configuration); // Applies CORS settings to all paths
           return source;
       }
   ```

---

## 5. `JwtFilter.java`

In accordance to what you did in `SecurityConfig`, you just set `JwtFilter` to replace the default filter used by Spring Boot.

So, Here is the implementation of that filtering.
   1. Since Spring Security only accepts `OncePerRequestFilter`, you need to make sure your `JwtFilter` extends `OncePerRequestFilter`, guaranteeing Spring executes it exactly once per incoming `HTTP request`.
   2. When extending that class, you will get an error: "Class JwtFilter must be declared abstract or implement abstract method `doFilterInternal(HttpServletRequest, HttpServletResponse, FilterChain)` in `OncePerRequestFilter`"
   3. So just override that method and implement your own logic into it.
      ```java
         @Override
         protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
              throws ServletException, IOException {
      ```
   4.    * When you are doing the filtering, you need to know what is that you are actually taking and passing from the request. If you look back at [this section](#3-what-why-and-how-jwt-is-implemented), you will remember that a token consist of 3 part. Inside the second part, there is information needed to do the authentication. 
         * To get to that part, you need to process the request coming from the front end. When you are trying to get the information from the request, you need to make sure you are getting the value from the correct header("`Authorization"`) and make sure it follows the `Bearer scheme`.
         * Checks if the request header is from `Authorization`. Then checks if the request includes `Authorization: Bearer <token>`.
         * `authHeader.substring(7)` strips off the 7 characters `"Bearer "` to isolate the raw `JWT string`. **Remember**, the data that we need only start after the 7 characters.("`Bearer "`)
         * Wraps `extractUsername(token)` in a try/catch so expired, malformed, or tampered tokens log a warning and pass through unauthenticated (resulting in a clean `401/403` later) instead of crashing the server with a `500` error.
         * Code example:
            ```java
               String authHeader = request.getHeader("Authorization");
               String token = null;
               String username = null;
               if ((Objects.nonNull(authHeader)) && (authHeader.startsWith("Bearer "))) {
                   token = authHeader.substring(7);
                   try {
                       username = jwtService.extractUsername(token);
                   } catch (JwtException | IllegalArgumentException e) {
                       logger.warn("Invalid or tampered JWT token rejected : " + e.getMessage());
                   }
               }
            ```
   5. Authenticate the `User` into `SecurityContextHolder`:
         * Verifies `username != null` and that the current request isn't already authenticated.
         * Loads the `user` from MySQL via `myUserDetailService.loadUserByUsername(username)` (which returns `UserPrinciple`).
         * Calls `jwtService.validateToken(token, userDetails)`.
         * Creates an authenticated `UsernamePasswordAuthenticationToken` containing `userDetails` and their roles (`userDetails.getAuthorities()`), attaches request metadata (`WebAuthenticationDetailsSource`), and stores it inside `SecurityContextHolder.getContext()`.
         * Once stored in `SecurityContextHolder`, Spring Security's URL rules (`SecurityConfig`) and `@PreAuthorize` checks immediately recognize who the user is and what roles they hold.
         * Code example:
           ```java
                if((Objects.nonNull(username)) && (Objects.isNull(SecurityContextHolder.getContext().getAuthentication()))) {
                    UserDetails userDetails = myUserDetailService.loadUserByUsername(username);
                    if(jwtService.validateToken(token, userDetails)) {
                        UsernamePasswordAuthenticationToken usernamePasswordAuthenticationToken =
                        new UsernamePasswordAuthenticationToken(userDetails, null, userDetails.getAuthorities());
                        usernamePasswordAuthenticationToken.setDetails(new WebAuthenticationDetailsSource().buildDetails(request));
                        SecurityContextHolder.getContext().setAuthentication(usernamePasswordAuthenticationToken);
                    }
                }
           ```
   6. Continue the Filter Chain:
         * Hands the request off to the next filter in Spring Security's chain and eventually to your `@RestController`.
         * Code example:
         ```java
            filterChain.doFilter(request, response);
         ```

---

## 6. JwtService

`JwtService.java` handles creating, signing, parsing, and validating `JWT tokens`:

Let's start with creating the `Jwt tokens`.

1. `generateToken()`
   * To create the token, you will need to use a HashMap of `String` and `Object` like this "`Map<String, Object>`".
   * This `HashMap` is meant to hold custom extra data you might want to pack inside the `JWT token`—such as `"role": "MANAGER"`, `"department": "Logistics"`, or `"module_warehouse": true`. Put whatever data that you find necessary.
   * Then we will use a 3rd party `jjwt-api` dependency called `Jwts`(`io.jsonwebtoken.Jwts`). It is the main utility and factory class from the popular `JJWT` (`Java JWT`) library, used to create, sign, parse, and validate `JSON Web Tokens` (`JWTs`).
   * Then use `.claim()` method which belongs to the `jjwt` library as well. It simply opens the "Claims (Payload) section" of the JWT builder so you can attach `.subject(...)`, `.issuedAt(...)`, `id()`, and `.expiration(...)` before closing that section with `.and()`.
   * Finally, use a key to secure the token using `.signWith()` and close it using `.compact()` method.
   * Code example:
   ```java
         public String generateToken(String username, Integer userId, String role) {
            Map<String, Object> extraClaims = new HashMap<>();
            extraClaims.put("role", role);
            return Jwts.builder()
                        .claims()
                        .add(extraClaims)
                        .id(userId.toString())
                        .subject(username)
                        .issuedAt(new Date(System.currentTimeMillis()))
                        .expiration(new Date(System.currentTimeMillis() + EXPIRATION_TIME))
                        .and()
                        .signWith(getKey())
                        .compact();
         }
   ```
2. Creating your own key(`getKey()`)
   * At the top of your class, you will need to have some private value specifically for this key generation.
   * Code example:
   ```java
        @Value("${app.jwt.secret-key}")
        private String secretKey;
        private volatile SecretKey runtimeCachedKey = null;
        private static final long EXPIRATION_TIME = 86400000; 
   ```
   * For secretKey, you can generate in 2 ways:
     * Option A(**OpenSSL in Terminal**)
     * `openssl rand -base64 32`
     * `rand 32` generates 32 cryptographically random bytes (256 bits), and `-base64` converts them into a safe 44-character text string like:
        * `9f8K2mP7xLq4vR1nZ8wT5yB3cJ6hN0dS+eG9aM2uI4o=`
     * Option B (**Using Java's `KeyGenerator`)
        * ```java
           KeyGenerator keyGen = KeyGenerator.getInstance("HmacSHA256");
           SecretKey secretKey = keyGen.generateKey();
           String base64Key = Base64.getEncoder().encodeToString(secretKey.getEncoded());
          ```
   * `runtimeCachedKey` variable is the backup way to tell Spring Boot if the secretKey was not written in the `application.properties`, it will automatically create one.
   * `EXPIRATION_TIME` is the timeout that you want to set for your user. It is in miliseconds. (86400000 miliseconds is equal to 24hours)

   * When you are done with the `secretKey`, you are ready to send that value to `.signWith` method.
   * Before you send the `secretKey`, you need to decode that key because Spring doesn't understand that key without being decoded.
   * So create a function to decode that key and also do the checking that `secretKey` does actually exist. If it doesn't exist, create one.
   * Code example:
   ```java
        private SecretKey getKey() {
            if(secretKey != null && !secretKey.trim().equalsIgnoreCase("NONE")) {
                try{
                    byte[] keyBytes = Decoders.BASE64.decode(secretKey);
                    return Keys.hmacShaKeyFor(keyBytes);
                } catch (IllegalArgumentException e) {
                    return Keys.hmacShaKeyFor(secretKey.getBytes());
            }
        }
            if (runtimeCachedKey == null) {
                synchronized (this) {
                    if (runtimeCachedKey == null) {
                        try {
                            KeyGenerator keyGenerator = KeyGenerator.getInstance("HmacSHA256");
                            runtimeCachedKey = keyGenerator.generateKey();
                        } catch (NoSuchAlgorithmException e) {
                            throw new RuntimeException("Failed to initialize backup security engine", e);
                        }
                    }
                }
            }
            return runtimeCachedKey;
        }
     ```
   3. Extract Information

      * If you realize in `JwtFilter`, it called a method from `JwtService`. Which is `jwtService.extractUsername(token);`.
      * So, you will need to create function to extract all the information needed. Which is `username`, `expirationTime`, `tokenStatus` and `role`. You can add more as according to your need.
      1. `extractUsername(String token)`
         * This function will be used to extract the `username`.
         * Code example:
         ```java
              public String extractUsername(String token) { 
                  return extractClaim(token, Claims::getSubject);
              }
         ```
      2. `extractExpiration`
         * This function will be used to extract `expiration`.
         * Code example:
         * ```java
              public Date extractExpiration(String token) { 
                  return extractClaim(token, Claims::getExpiration);
              }
           ```
      3. `extractTokenStatus`
         * This function will be used to call `extractExpiration` function, then compare with the current date.
         * Code example:
         * ```java
              public boolean extractExpirationStatus(String token) { 
                  return extractExpiration(token).before(new Date());
              }
           ```
      4. `extractRole`
         * This function will be used to extract `role`.
         * Code example:
           ```java
              public String extractRole(String token) {
                  Claims claims = extractAllClaim(token);
                  return claims.get("role",String.class);
              }
           ```
      5. `extractUserId`
         * This function will be used to extract `userId`.
         ```java
            public String extractUserId(String token) {
                  return extractClaim(token, Claims::getId);
              }
         ```
      6. `extractClaim`
         * If you realize, some of the function that is used to extract data is calling this function.
         * So you will create this function that accept a String and a functional interface(`Function<Claims, T>`) and return a generic type of data(`T`)
         * `<T>` is the return type, defined using **Java Generics**. `T`, which might be a short-form for `Type`, acts as a placeholder meaning "any object type" (String, Date, Integer, etc.), determined when the method is called.
         * When writing a return type of type generic, you need to follow a strict Java syntax. Whenever a method introduces a Generic placeholder type (`T`), you MUST declare `<T>` right before the actual return type (`T`).
         * They are not two return types—they have two completely different jobs:
           * The first <`T`> (Declaration): Tells the Java compiler, "Hey! `T` is not a real class name like `String` or `User`—it is a flexible placeholder variable for whatever type gets passed in later."
           * The second `T` (Actual Return Type): Tells Java, "This method will return an object of whatever type T turns out to be."
         * In Java, `Function<Claims, T>` is a built-in functional interface that takes `Claims` object as input and returns a result of generic type `T`.
           * `Claims` is the input type. In `JWT` libraries, this hold the decoded payload data of a token.
           * Remember when you use `Claims` in `generateToken()` function to opens the "Claims (Payload) section" of the JWT builder? All the value that is stored in the JWT Builder. Now you will extract that data.
           * When you are receiving a function like getExpiration,getSubject, etc. That function is originally coming from Claims.
         * You will need to extract all the claim and assign it to a `Claims`. To do this, it would be better to create another function called `extractAllClaim` and assign the return of that function to a Claims.
         * Finally, take the function that were passed earlier, use `apply` method with the `Claims` as the passing variable. Then `return` it.
         * Code example:
         ```java
              public <T> T extractClaim(String token, Function<Claims, T> claimResolver) {
                  final Claims claims = extractAllClaim(token);
                  return claimResolver.apply(claims);
              }
         ```
      7. `extractAllClaim`
         * This is the real function that extract all the information from `Claims`.
         * For this function, you will need to receive a String of `token` from the caller function.
         * You will use `Jwts` from `jjwt` library. First use `parser` method.
         * Then continue with `verifyWith` and insert the key that we used inside `generatingToken()` function earlier.
         * Followed by `build` method.
         * Then `parseSignedClaims`. Use the `token` that was passed into the function as the variable to passed into that method.
         * Finally `getPayload()` method.
         * Code example:
         ```java
            public Claims extractAllClaim(String token) {
                return Jwts.parser()
                .verifyWith(getKey())
                .build()
                .parseSignedClaims(token)
                .getPayload();
            }
         ```
   4. ValidateToken
      
      * What this function do is to validate the `token` against a `UserDetails` object to see if the username is the same and if the token has not expired. 
      * So create a function that return a boolean and accept a `token` and a `UserDetails` object.
      * First you will need to extract the `username` from the `token`.
      * Then check if that `username` is equals to the `username` from `UserDetails`.
      * Finally, you need to check if the token is expired by calling `extractExpirationStatus`
      * Code example:
      ```java
         public boolean validateToken(String token, UserDetails userDetails) {
            final String userName = extractUsername(token);
            return (userName.equals(userDetails.getUsername()) && !extractExpirationStatus(token));
         }
      ```
---
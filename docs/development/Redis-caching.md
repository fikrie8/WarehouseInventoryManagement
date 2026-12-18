<div align="center">

# Redis Caching & Spring Cache Architecture Guide
**How WareHub Accelerates Inventory Reads, Serializes JSON in Spring Boot 4.0, and Prevents Stale Data**

</div>

---

## Table of Contents
* [1. Introduction: What Is Redis & Why WareHub Uses It](#1-introduction-what-is-redis--why-warehub-uses-it)
* [2. Real-Life Analogy: The Warehouse Clipboards vs. The Filing Cabinet](#2-real-life-analogy-the-warehouse-clipboards-vs-the-filing-cabinet)
* [3. Step 1: Adding Redis to pom.xml, docker-compose.yml, and application.properties](#3-step-1-adding-redis-to-pomxml-docker-composeyml-and-applicationproperties)
* [4. Step 2: Writing RedisConfig.java (Step-by-Step Breakdown)](#4-step-2-writing-redisconfigjava-step-by-step-breakdown)
    * [1. cacheManager()](#1-cachemanager)
    * [2. errorHandler()](#2-errorhandler)
* [5. Step 3: Using @Cacheable, @CacheEvict, and @Caching Across Services](#5-step-3-using-cacheable-cacheevict-and-caching-across-services)
    * [1. InventoryService](#1-inventoryservice)
    * [2. InventoryAnalysisService](#2-inventoryanalysisservice)

---

## 1. Introduction: What Is Redis & Why WareHub Uses It

**Redis (Remote Dictionary Server)** is an ultra-fast, in-memory key-value data store. Unlike PostgreSQL or MySQL—which store data permanently on a hard drive or SSD—Redis keeps data directly inside **RAM (server memory)**, allowing it to read and write data in **sub-milliseconds**.

### Why Redis Is Implemented in This Project
1. **Eliminating Repetitive Database Queries (`InventoryService`):**
    * Warehouse floor workers and managers load the master inventory list (`GET /inventory/get-all-inventory`) constantly. Without Redis, every page refresh runs a full `SELECT` query against `PostgreSQL`. With Redis, the first request fetches from `PostgreSQL` and stores the result in memory; every subsequent request reads straight from Redis.
2. **Accelerating Heavy Report Aggregations (`InventoryAnalysisService`):**
    * Daily activity reports (`GET /inventory/analysis/daily-report`) merge and sum inbound and outbound transactions across multiple tables. Caching these computed DTO reports prevents redundant database scans when managers switch tabs.
3. **Cross-Domain Cache Invalidation (`InboundService` & `OutboundService`):**
    * Because inbound receipts and outbound shipments modify stock quantities in `Inventory`, WareHub automatically clears (`@CacheEvict`) stale inventory and report caches the exact millisecond stock changes—ensuring users **never** see outdated stock numbers.

---

## 2. Real-Life Analogy: The Warehouse Clipboards vs. The Filing Cabinet

Imagine your warehouse manager needs to check the current stock count of all 100 items:

* **Without Redis (The Basement Filing Cabinet):**
  Every time a worker asks *"How many Wireless Mice do we have?"*, the manager walks down to the basement (**PostgreSQL on disk**), unlocks the filing cabinet, counts the records, and walks back upstairs. If 50 workers ask in one minute, the manager makes 50 trips down to the basement—even though nothing changed.
* **With Redis (The Sticky Note on the Desk):**
    1. The first time someone asks, the manager goes to the basement (**Cache Miss**), gets the answer, and writes it on a bright sticky note on their desk (**Redis in RAM**).
    2. For the next 10 minutes (**TTL = 10 minutes**), whenever anyone asks, the manager reads straight from the sticky note in 0.1 seconds (**Cache Hit**).
    3. The moment a delivery truck arrives or ships boxes out (`Inbound` / `Outbound`), the manager immediately **rips up the sticky note** (`@CacheEvict`) so nobody accidentally reads outdated numbers.

---

## 3. Step 1: Adding Redis to `pom.xml`, `docker-compose.yml`, and `application.properties`

### 1. Add the Spring Data Redis Starter (`pom.xml`)
Add `spring-boot-starter-data-redis` inside `<dependencies>`. Because our parent POM is Spring Boot `4.0.3`, Maven automatically manages compatible versions for Spring Data Redis 4.0 and Lettuce (the non-blocking Redis client):

```xml
    <dependency>
        <groupId>org.springframework.boot</groupId>
        <artifactId>spring-boot-starter-data-redis</artifactId>
    </dependency>
```

### 2. Add the Redis Container (`docker-compose.yml`)
Define a lightweight `redis:7-alpine` service with a `redis-cli ping` healthcheck, and configure `backend` to wait until Redis is healthy before starting:

```yaml
  services:
    redis:
      image: redis:7-alpine
      container_name: inventory_redis
      ports:
        - "6379:6379"
      healthcheck:
        test: ["CMD", "redis-cli", "ping"]
        interval: 10s
        timeout: 5s
        retries: 5
```

Inside the `backend` service under `depends_on:` and `environment:`:
```yaml
  backend:
    depends_on:
      auth-db:
        condition: service_healthy
      warehouse-db:
        condition: service_healthy
      redis:
        condition: service_healthy
  environment:
        - SPRING_DATA_REDIS_HOST=redis
        - SPRING_DATA_REDIS_PORT=6379
```

### 3. Configure Environment Fallback (`application.properties`)
Add these properties so Spring Boot connects to `redis:6379` when running inside Docker, while falling back to `localhost:6379` when running locally in IntelliJ IDEA:

```properties
spring.data.redis.host=${SPRING_DATA_REDIS_HOST:localhost}
spring.data.redis.port=${SPRING_DATA_REDIS_PORT:6379}
```

---

## 4. Step 2: Writing `RedisConfig.java` (Step-by-Step Breakdown)

### Why `RedisConfig.java` Is Needed

By default, Spring Cache uses `JdkSerializationRedisSerializer`, which converts Java objects into unreadable binary bytes (`\xac\xed\x00\x05...`), forces every `Data Transfer Object(DTO)` to implement `Serializable`, and uses a single global expiration time for every cache. `RedisConfig.java` replaces those defaults with **human-readable JSON serialization**, **custom TTLs per cache**, and **fault-tolerant error handling**.

### For the top of the class :

```java
    @Configuration
    @EnableCaching
    @Slf4j
    public class RedisConfig implements CachingConfigurer {
```
   * **`@Configuration`**: First you need to tell Spring that this `RedisConfig` is a configuration class. So don't forget to add the `@Configuration` annotation at the top.
   * **`@EnableCaching`**: You will also need to put `@EnableCaching`. It turns on Spring’s annotation-driven caching machinery. Without it, annotations like `@Cacheable`, `@CachePut`, and `@CacheEvict` are basically ignored. In a Redis setup, it doesn't configure Redis itself. It wires Spring’s cache interceptors, so they can talk to whatever CacheManager (such as RedisCacheManager) is backing the app.
   * Implement `CachingConfigurer` interface. It lets you explicitly configure how annotation-driven caching (`@Cacheable`, `@CacheEvict`, etc.) resolves caches, generates keys, and handles errors—usually on a `@Configuration` class annotated with `@EnableCaching`. Also, you will need it to override `errorHandler()` so you can customize how Spring reacts if Redis is unreachable.

### What are the method that you should write in this file?

#### 1. cacheManager()
   * To create the `cacheManager()`, it needs to have a return type of `CacheManager`. In `Spring Redis library`, one of the class that implements the `CacheManager` is `RedisCacheManager`. So use that Object as the return type for `cacheManager`.
   * Also, write this method to accept `RedisConnectionFactory` as a passing argument because you will need it when building the returned `RedisCacheManager` object.
   * Inside this method, you want to make a Spring Data Redis 4.0 (Jackson 3) JSON serializer with polymorphic type safety
   * So, create a `GenericJacksonJsonRedisSerializer` object first :
     * When creating this object, look into `GenericJacksonJsonRedisSerializer` and call the `.builder()` method.
     * Then followed by `.enableDefaultTyping()`. You will need to pass the `BasicPolymorphicTypeValidator` object to this method.
     * So create a `BasicPolymorphicTypeValidator` object using `.builder()` method followed by `allowIfBaseType().` with specifying that `Object.class` as the passing argument, then finish with `build()` method.
     * Finally complete the object creation with `.build()` method.
   * Then, create a `RedisCacheConfiguration` object. This is an immutable configuration class in Spring Data Redis that defines how individual RedisCache entries are stored, serialized, prefixed, and expired.
   * When creating `RedisCacheConfiguration`, you need to set the config that will be bound to it.
     * First call the `defaultCacheConfig()` method.
     * Then, followed by `.entryTtl()` method, which is used to set the Time-To-Live (TTL). The exact duration a cached item stays valid before it automatically expires and gets deleted. I would put `Duration.ofMinutes(10)` as the passing argument. You can put in whatever value that you like.
     * Then, followed by `.disableCachingNullValues()` method. This setting ensures that only valid, non-null data is saved to your cache.
     * Then, followed by `.serializeKeysWith()` method, this sets the serializer (and deserializer) used to convert cache keys between Java `Strings` and raw bytes in Spring Data Redis's. For this method passing argument, you need to look into `RedisSerializationContext` interface, then followed by looking into `.SerializationPair`. Inside this interface you will call `.fromSerializer()` method and pass `new StringRedisSerializer()` as the passing argument.
     * Finally, you end with calling `.serializeValuesWith()` method. This method sets the `SerializationPair` used to serialize (write) and deserialize (read) cache values. For this method passing argument, you need to look into `RedisSerializationContext` interface, then followed by looking into `.SerializationPair`. Inside this interface you will call `fromSerializer()` method and pass `GenericJacksonJsonRedisSerializer` object that you create earlier.
     * Create as many `RedisCacheConfiguration` object as you need if you want to have multiple configuration object with different value.
   * If you're planning to use multiple configuration, create a variable of `Map`. Set `String` as the `Key Type` and `RedisCacheConfiguration` as the `Value Type`. It will look something like this `Map<String, RedisCacheConfiguration>`.
     * This variable will be used to store a list of cache configurations. The value from `Key Type` will be used as a `prefix` when creating a `key`. A `prefix` acts as the unique label or address used to find, retrieve, or delete a specific piece of stored data (the value).
     * Because Redis is a key-value store, it doesn't search through data like a traditional database table; it jumps directly to the exact data using this label.
     * Put the `KEY Type` and the `Key Value` into the `Map` using the `.put()` method.
     * While putting the `Key Value`, you can overwrite the TTL value for that specific `prefix`. Just call the `.entryTtl()` method and put the new value as the passing argument.
   * Finally, set the `RedisCacheManager`.
     * Look into `RedisCacheManager` class and call the `.builder()` method.
     * After that, call the `cacheDefaults()` method with `RedisCacheConfiguration` as the passing argument.
     * If you create the `Map` variable earlier, then you will follow up by calling the `.withInitialCacheConfigurations()` method with the `Map` variable as the passing argument.
     * If you just have 1 `RedisCacheConfiguration`, you do not need to call `.withInitialCacheConfigurations()` method.
     * Finally, you call the `.build()` method.
     * Code example:
   ```java
       @Bean
        public RedisCacheManager cacheManager(RedisConnectionFactory connectionFactory) {
            // 1. Configure Jackson 3 JSON Serializer (Spring Data Redis 4.0 standard)
            GenericJacksonJsonRedisSerializer jsonSerializer = GenericJacksonJsonRedisSerializer.builder()
                    .enableDefaultTyping(
                            BasicPolymorphicTypeValidator.builder()
                                    .allowIfBaseType(Object.class)
                                    .build()
                    )
                    .build();
    
            // 2. Define Default Cache Settings
            RedisCacheConfiguration defaultConfig = RedisCacheConfiguration.defaultCacheConfig()
                    .entryTtl(Duration.ofMinutes(10))
                    .disableCachingNullValues()
                    .serializeKeysWith(
                            RedisSerializationContext.SerializationPair.fromSerializer(new StringRedisSerializer())
                    )
                    .serializeValuesWith(
                            RedisSerializationContext.SerializationPair.fromSerializer(jsonSerializer)
                    );
    
            // 3. Configure Per-Cache Tailored TTLs
            Map<String, RedisCacheConfiguration> cacheConfigurations = new HashMap<>();
            cacheConfigurations.put("inventoryList", defaultConfig.entryTtl(Duration.ofMinutes(10)));
            cacheConfigurations.put("dailyReport", defaultConfig.entryTtl(Duration.ofMinutes(30)));
    
            // 4. Build and Return the RedisCacheManager Bean
            return RedisCacheManager.builder(connectionFactory)
                    .cacheDefaults(defaultConfig)
                    .withInitialCacheConfigurations(cacheConfigurations)
                    .build();
        }
   ```

#### 2. errorHandler()

   * In Spring Cache (with Redis), `errorHandler` (specifically a `CacheErrorHandler` bean or `CachingConfigurer.errorHandler())` intercepts exceptions thrown during cache operations—like `@Cacheable`, `@CachePut`, and `@CacheEvict`—so a Redis hiccup doesn't automatically blow up your request.
   * Redis itself doesn't have a built-in `errorHandler` concept; errors are normally thrown as exceptions or returned as error types depending on the library.
   * **Why It Matters in Production:** By default, if the Redis container crashes or restarts, Spring throws a `RedisConnectionFailureException` and crashes every API request with `500 Internal Server Error`.
   * A custom `CacheErrorHandler` gives you separate hooks for each operation:
     * handleCacheGetError — reading from Redis failed (often where you log and let Spring fall back to running your method / DB).
     * handleCachePutError — writing to Redis failed.
     * handleCacheEvictError — deleting a key failed.
     * handleCacheClearError — clearing a cache region failed.
   * **How `errorHandler()` Solves It:** Overrides `handleCacheGetError`, `handleCachePutError`, `handleCacheEvictError`, and `handleCacheClearError` to simply log a warning (`log.warn(...)`) and let the method proceed directly to PostgreSQL—keeping the service running even if Redis goes offline.
   * You can overwrite the hook(`handleCacheGetError`/`handleCachePutError`/`handleCacheEvictError`/`handleCacheClearError`) and implements your own idea on how to deal with the exception.
   * Code example:
      ```java
          @Override
          public CacheErrorHandler errorHandler() {
              return new CacheErrorHandler() {
                  @Override
                  public void handleCacheGetError(RuntimeException e, Cache cache, Object key) {
                      log.warn("Redis GET failed for cache '{}' key '{}'. Falling back to DB. Reason: {}",
                              cache.getName(), key, e.getMessage());
                  }
    
                  @Override
                  public void handleCachePutError(RuntimeException e, Cache cache, Object key, Object value) {
                      log.warn("Redis PUT failed for cache '{}' key '{}'. Reason: {}",
                              cache.getName(), key, e.getMessage());
                  }
    
                  @Override
                  public void handleCacheEvictError(RuntimeException e, Cache cache, Object key) {
                      log.warn("Redis EVICT failed for cache '{}' key '{}'. Reason: {}",
                      cache.getName(), key, e.getMessage());
                  }
    
                  @Override
                  public void handleCacheClearError(RuntimeException e, Cache cache) {
                      log.warn("Redis CLEAR failed for cache '{}'. Reason: {}",
                      cache.getName(), e.getMessage());
                      }
              };
          }
      ```

---

## 5. Step 3: Using `@Cacheable`, `@CacheEvict`, and `@Caching` Across Services

| Annotation | Purpose | When It Runs |
| :--- | :--- | :--- |
| **`@Cacheable`** | Checks Redis **before** executing the method. If found (**Cache Hit**), returns immediately without touching PostgreSQL. If missing (**Cache Miss**), runs the method and saves the result into Redis. | Read (`GET`) methods |
| **`@CacheEvict`** | Deletes outdated entries from Redis **after** a database write succeeds so the next read fetches fresh data. | Create, Update, Delete (`POST`, `PUT`, `DELETE`) methods |
| **`@Caching`** | Groups multiple `@CacheEvict` rules on a single method when one action affects more than one cache namespace. | Cross-domain mutations (`Inbound` & `Outbound`) |

---

For this application, there are 4 services that will be using caching.

### 1. `InventoryService`

   * For this service, the `getAllInventory` will be using the cache. You do not want to keep querying the database everytime a user click on `Inventory` page.
   * So, cache will be used as data reference to keep the list of inventory **UNTIL** an update happen to the list either from `Inventory register/update/delete`, `Inbound register/update/delete` or `Outbound register/update/delete`.
   * There are 2 things that need to be done in the service class. Populating the `Cache`, which is to `getAllInventory` method. Then evicting the `Cache` on Inventory and Inbound/Outbound changes, which is `singleRegister`,`bulkRegister`,`updateInventory` and `deleteInventory`.
   * **Populating the Cache (`getAllInventory`):**
   * You need to put `@Cacheable` on top of the method. Then put the `prefix` value that you wrote inside the `RedisConfig` as the value to set here. Name the variable that hold `prefix` as `value`. 
   * After that, you need to set the `identifier`. Name the variable that hold `identifier` as `key`.
   * When you combined `prefix`, a `separator` and `identifier`, you will get a `full key`.
   * Something like this :
     `"inventoryList::all"`
   * Code example:
   ```java
       @Cacheable(value = "inventoryList", key = "'all'")
       public RequestRespondInventory getAllInventory() {
   ```
   * **Populating the Eviction (`InventoryService, InboundService, OutboundService`):**
   * You need to put `@CacheEvict` on top of all other method that will be triggering the eviction(deleting the full key).
   * Put the same `prefix` used earlier. Name the variable that hold `prefix` as value.
   * After that, you need to set the `identifier`. Name the variable that hold `identifier` as `key`.
   * Code example
   ```java
       @CacheEvict(value = "inventoryList", key = "'all'")
       public RequestRespondInventory deleteInventory(Integer requestInventoryById) {
   ```
   * Why did you have to use `key`(`key = "'all'"`) as the variable to the `identifier` instead of using `allEntries`(`allEntries = true`)?
   * By targeting the exact `full key` that has `identifier` `key = 'all'`, it executes a direct, instant DEL `inventoryList::all` command in Redis, rather than scanning all keys with KEYS/SCAN.

### 2. InventoryAnalysisService

   * For this service, the `getDailyReport` will be using the cache. You do not want to keep querying the database everytime a user click on `Analysis` tab.
   * So, cache will be used as data reference to keep the data of inbound/outbound **UNTIL** an update happen to the list either  from `Inbound register/update/delete` or `Outbound register/update/delete`.
   * There are 2 things that need to be done in the service class. Populating the `Cache`, which is to `getDailyReport` method. Then evicting the `Cache` on Inbound/Outbound changes, which is `register`,`bulkRegister`,`update` and `delete`.
   * **Populating the Daily Report Cache (`getDailyReport`)**
   * You need to put `@Cacheable` on top of the method. Then put the `prefix` value that you wrote inside the `RedisConfig` as the value to set here. Name the variable that hold `prefix` as value.
   * After that, you need to set the `identifier`. Name the variable that hold `identifier` as `key`.
   * When you combined `prefix`, a `separator` and `identifier`, you will get a `full key`.
   * Something like this :
       `"dailyReport::2026-12-15"`
   * Code example:
   ```java
        @Cacheable(
            value = "dailyReport",
            key = "#date == null ? T(java.time.LocalDate).now().toString() : new java.text.SimpleDateFormat('yyyy-MM-dd').format(#date)"
        )
   ```
   * Uses SpEL (Spring Expression Language) to normalize the cache key to yyyy-MM-dd (e.g., dailyReport::2026-12-15). That way, calling /daily-report with `date=null` and calling it with today's explicit date share the exact same Redis entry instead of duplicating data.
   * **Populating the Eviction (`InboundService, OutboundService`):**
   * Then you need to put `@CacheEvict` on top of all other method that will be triggering the eviction(deleting the full key).
   * For Inbound and Outbound Service, the eviction is different than the Inventory Service.
   * This is because Inbound and Outbound Service will apply 2 `@CacheEvict`. Remember that we have already set the annotation for `@CacheEvict(value = "inventoryList", key = "'all'")`?
   * Now we need to do another one for `InventoryAnalysis`.
   * Put the same `prefix` used earlier for `InventoryAnalysis`. Name the variable that hold `prefix` as `value`.
   * After that, you need to set the `identifier`. Name the variable that hold `identifier` as `key`.
   * Now that we have 2 `@CacheEvict`, we need a wrapper to hold 2 `@CacheEvict` called `@Caching`.
   * So put the `@Caching` annotation first, then followed by `evict = {}`. You will put the 2 @CacheEvict inside the curly bracket.
   * `@Caching` guarantees both caches are invalidated atomically once the database transaction commits.
   * Code example:
   ```java
        @Caching(evict = {
            @CacheEvict(value = "inventoryList", key = "'all'"),
            @CacheEvict(value = "dailyReport", allEntries = true)
        })
   ```

---
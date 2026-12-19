package com.fikrie.warehub.integration.CyberSecurityAttack;

import com.fikrie.warehub.datatransferobject.RequestRespondInbound;
import com.fikrie.warehub.datatransferobject.RequestRespondInventory;
import com.fikrie.warehub.datatransferobject.RequestRespondUser;
import com.fikrie.warehub.model.auth.Users;
import com.fikrie.warehub.model.warehouse.Inventory;
import com.fikrie.warehub.repository.auth.UserRepo;
import com.fikrie.warehub.repository.warehouse.InboundRepo;
import com.fikrie.warehub.repository.warehouse.InventoryRepo;
import com.fikrie.warehub.repository.warehouse.OutboundRepo;
import com.fikrie.warehub.service.JwtService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.TestRestTemplate;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureTestRestTemplate;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.*;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;

import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureTestRestTemplate
public class RateLimitTest {

    @Autowired
    private TestRestTemplate restTemplate;

    @Autowired
    private StringRedisTemplate redisTemplate;

    @Autowired
    private UserRepo userRepo;

    @Autowired
    private InventoryRepo inventoryRepo;

    @Autowired
    private InboundRepo inboundRepo;

    @Autowired
    private OutboundRepo outboundRepo;

    @Autowired
    private JwtService jwtService;

    @Autowired
    private PasswordEncoder passwordEncoder;

    private String managerToken;

    @BeforeEach
    void setUp() {
        userRepo.deleteAll();
        inboundRepo.deleteAll();
        outboundRepo.deleteAll();
        inventoryRepo.deleteAll();

        // Clean up any existing rate_limit:* keys in Redis so tests start fresh
        Set<String> rateLimitKeys = redisTemplate.keys("rate_limit:*");
        if (rateLimitKeys != null && !rateLimitKeys.isEmpty()) {
            redisTemplate.delete(rateLimitKeys);
        }

        Users manager = new Users();
        manager.setUsername("RateLimitManager");
        manager.setEmail("ratelimit@example.com");
        manager.setPassword(passwordEncoder.encode("Password123!"));
        manager.setRole("MANAGER");
        manager.setDepartment("MANAGEMENT");
        userRepo.save(manager);

        managerToken = jwtService.generateToken(manager);

        Inventory item = new Inventory();
        item.setSku("SKU-RATE-001");
        item.setCategory("Electronics");
        item.setName("Test Item");
        item.setLocation("Zone A");
        item.setQuantity(10);
        item.setSupplier("TestSupplier");
        inventoryRepo.save(item);
    }

    @Test
    @DisplayName("POST /login: Should allow 10 requests per minute and block the 11th with 429 Too Many Requests")
    void loginEndpoint_ExceedingAuthLimit_Returns429TooManyRequests() {
        RequestRespondUser loginRequest = new RequestRespondUser();
        loginRequest.setUsername("RateLimitManager");
        loginRequest.setPassword("WrongPassword!");

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.set("X-Forwarded-For", "192.168.1.50");

        // First 10 requests should pass rate limiter (returning 401/403/400 from bad password, NOT 429)
        for (int i = 1; i <= 10; i++) {
            ResponseEntity<RequestRespondUser> res = restTemplate.exchange(
                    "/login",
                    HttpMethod.POST,
                    new HttpEntity<>(loginRequest, headers),
                    RequestRespondUser.class
            );
            assertThat(res.getStatusCode()).isNotEqualTo(HttpStatus.TOO_MANY_REQUESTS);
            assertThat(res.getHeaders().getFirst("X-RateLimit-Limit")).isEqualTo("10");
        }

        // 11th request within the same minute must be rejected with 429
        ResponseEntity<RequestRespondUser> blockedResponse = restTemplate.exchange(
                "/login",
                HttpMethod.POST,
                new HttpEntity<>(loginRequest, headers),
                RequestRespondUser.class
        );

        assertThat(blockedResponse.getStatusCode()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
        assertThat(blockedResponse.getHeaders().getFirst("X-RateLimit-Remaining")).isEqualTo("0");
        assertThat(blockedResponse.getHeaders().getFirst("Retry-After")).isNotNull();
        assertThat(blockedResponse.getBody()).isNotNull();
        assertThat(blockedResponse.getBody().getMessage()).contains("Rate limit exceeded");
    }

    @Test
    @DisplayName("GET /inventory: General bucket should remain unaffected even if Auth bucket is exhausted")
    void generalEndpoint_UsesSeparateBucketFromAuth() {
        // Exhaust auth bucket for IP 10.0.0.99
        HttpHeaders authHeaders = new HttpHeaders();
        authHeaders.setContentType(MediaType.APPLICATION_JSON);
        authHeaders.set("X-Forwarded-For", "10.0.0.99");

        RequestRespondUser loginRequest = new RequestRespondUser();
        loginRequest.setUsername("RateLimitManager");
        loginRequest.setPassword("WrongPassword!");

        for (int i = 0; i < 11; i++) {
            restTemplate.exchange("/login", HttpMethod.POST, new HttpEntity<RequestRespondUser>(loginRequest, authHeaders), RequestRespondUser.class);
        }

        // Authenticated GET to general endpoint should still succeed with 200 OK
        HttpHeaders bearerHeaders = new HttpHeaders();
        bearerHeaders.setBearerAuth(managerToken);
        bearerHeaders.set("X-Forwarded-For", "10.0.0.99");

        ResponseEntity<RequestRespondInventory> inventoryRes = restTemplate.exchange(
                "/inventory/get-all-inventory",
                HttpMethod.GET,
                new HttpEntity<>(bearerHeaders),
                RequestRespondInventory.class
        );

        assertThat(inventoryRes.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(inventoryRes.getHeaders().getFirst("X-RateLimit-Limit")).isEqualTo("100");
    }

    @Test
    @DisplayName("POST /bulk-upload: Should block 6th bulk upload request within 1 minute with 429 Too Many Requests")
    void bulkUploadEndpoint_ExceedingBulkLimit_Returns429TooManyRequests() {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(managerToken);
        headers.setContentType(MediaType.MULTIPART_FORM_DATA);

        ByteArrayResource dummyFile = new ByteArrayResource(new byte[]{1, 2, 3}) {
            @Override
            public String getFilename() {
                return "dummy.xlsx";
            }
        };

        MultiValueMap<String, Object> body = new LinkedMultiValueMap<>();
        body.add("file", dummyFile);
        body.add("headerIndex", "0");

        // First 5 requests pass rate limiter (even if dummy file fails parsing with 409)
        for (int i = 1; i <= 5; i++) {
            ResponseEntity<RequestRespondInbound> res = restTemplate.exchange(
                    "/inbound/register-inbound/bulk-upload",
                    HttpMethod.POST,
                    new HttpEntity<>(body, headers),
                    RequestRespondInbound.class
            );
            assertThat(res.getStatusCode()).isNotEqualTo(HttpStatus.TOO_MANY_REQUESTS);
            assertThat(res.getHeaders().getFirst("X-RateLimit-Limit")).isEqualTo("5");
        }

        // 6th bulk upload request within 1 minute must return 429
        ResponseEntity<RequestRespondInbound> blockedResponse = restTemplate.exchange(
                "/inbound/register-inbound/bulk-upload",
                HttpMethod.POST,
                new HttpEntity<>(body, headers),
                RequestRespondInbound.class
        );

        assertThat(blockedResponse.getStatusCode()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
        assertThat(blockedResponse.getBody()).isNotNull();
        assertThat(blockedResponse.getBody().getMessage()).contains("Rate limit exceeded");
    }
}

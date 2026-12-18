package com.fikrie.warehub.integration.DataModification;

import com.fikrie.warehub.datatransferobject.RequestRespondAnalysis;
import com.fikrie.warehub.datatransferobject.RequestRespondInbound;
import com.fikrie.warehub.datatransferobject.RequestRespondInventory;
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
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.http.*;

import java.time.LocalDate;
import java.util.Date;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureTestRestTemplate
public class RedisCacheIntegrationTest {

    @Autowired
    private TestRestTemplate restTemplate;

    @Autowired
    private JwtService jwtService;

    @Autowired
    private UserRepo userRepo;

    @Autowired
    private InventoryRepo inventoryRepo;

    @Autowired
    private InboundRepo inboundRepo;

    @Autowired
    private OutboundRepo outboundRepo;

    @Autowired
    private CacheManager cacheManager;

    private String managerToken;

    @BeforeEach
    void setUp() {
        userRepo.deleteAll();
        inboundRepo.deleteAll();
        outboundRepo.deleteAll();
        inventoryRepo.deleteAll();

        // Clear Redis caches before every test so tests remain completely isolated
        Cache inventoryCache = cacheManager.getCache("inventoryList");
        if (inventoryCache != null) {
            inventoryCache.clear();
        }
        Cache dailyReportCache = cacheManager.getCache("dailyReport");
        if (dailyReportCache != null) {
            dailyReportCache.clear();
        }

        Users manager = new Users();
        manager.setUsername("CacheManager");
        manager.setEmail("cachemanager@example.com");
        manager.setRole("MANAGER");
        manager.setDepartment("MANAGEMENT");
        userRepo.save(manager);

        managerToken = jwtService.generateToken(manager);

        Inventory item = new Inventory();
        item.setSku("SKU-REDIS-001");
        item.setCategory("Electronics");
        item.setName("Barcode Scanner");
        item.setLocation("Zone A");
        item.setQuantity(25);
        item.setSupplier("Zebra");
        inventoryRepo.save(item);
    }

    private HttpHeaders authHeaders() {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(managerToken);
        headers.setContentType(MediaType.APPLICATION_JSON);
        return headers;
    }

    @Test
    @DisplayName("GET Inventory: Should cache result in Redis on first call and serve from cache on second call")
    void getAllInventory_PopulatesAndServesFromRedisCache() {
        // 1. First request: Cache miss -> queries PostgreSQL and stores in Redis under 'inventoryList::all'
        ResponseEntity<RequestRespondInventory> firstResponse = restTemplate.exchange(
                "/inventory/get-all-inventory",
                HttpMethod.GET,
                new HttpEntity<>(authHeaders()),
                RequestRespondInventory.class
        );

        assertThat(firstResponse.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(firstResponse.getBody()).isNotNull();
        assertThat(firstResponse.getBody().getListOfInventoryDTO()).hasSize(1);

        // Verify entry now exists inside Redis CacheManager
        Cache inventoryCache = cacheManager.getCache("inventoryList");
        assertThat(inventoryCache).isNotNull();
        assertThat(inventoryCache.get("all")).isNotNull();

        // 2. Delete directly from PostgreSQL bypassing service @CacheEvict to prove second call reads from Redis
        inventoryRepo.deleteAll();

        ResponseEntity<RequestRespondInventory> secondResponse = restTemplate.exchange(
                "/inventory/get-all-inventory",
                HttpMethod.GET,
                new HttpEntity<>(authHeaders()),
                RequestRespondInventory.class
        );

        assertThat(secondResponse.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(secondResponse.getBody()).isNotNull();
        assertThat(secondResponse.getBody().getListOfInventoryDTO()).hasSize(1);
        assertThat(secondResponse.getBody().getListOfInventoryDTO().get(0).sku()).isEqualTo("SKU-REDIS-001");
    }

    @Test
    @DisplayName("POST Inventory: Should evict 'inventoryList' cache so subsequent GET returns updated items")
    void registerInventory_EvictsInventoryCache() {
        // 1. Populate cache first
        restTemplate.exchange(
                "/inventory/get-all-inventory",
                HttpMethod.GET,
                new HttpEntity<>(authHeaders()),
                RequestRespondInventory.class
        );
        assertThat(cacheManager.getCache("inventoryList").get("all")).isNotNull();

        // 2. Register a second item -> triggers @CacheEvict(value = "inventoryList", allEntries = true)
        RequestRespondInventory newItem = new RequestRespondInventory();
        newItem.setSku("SKU-REDIS-002");
        newItem.setCategory("Storage");
        newItem.setName("Label Printer");
        newItem.setLocation("Zone B");
        newItem.setQuantity(10);
        newItem.setSupplier("Brother");
        ResponseEntity<RequestRespondInventory> postResponse = restTemplate.exchange(
                "/inventory/register-inventory/single-upload",
                HttpMethod.POST,
                new HttpEntity<>(newItem, authHeaders()),
                RequestRespondInventory.class
        );

        assertThat(postResponse.getStatusCode()).isEqualTo(HttpStatus.OK);
        // 3. Verify cache key was evicted immediately after write
        assertThat(cacheManager.getCache("inventoryList").get("all")).isNull();

        // 4. Next GET refills cache with both items
        ResponseEntity<RequestRespondInventory> refreshedResponse = restTemplate.exchange(
                "/inventory/get-all-inventory",
                HttpMethod.GET,
                new HttpEntity<>(authHeaders()),
                RequestRespondInventory.class
        );
        assertThat(refreshedResponse.getBody()).isNotNull();
        assertThat(refreshedResponse.getBody().getListOfInventoryDTO()).hasSize(2);
    }

    @Test
    @DisplayName("POST Inbound: Should evict both 'inventoryList' and 'dailyReport' caches when stock changes")
    void registerInbound_EvictsInventoryAndDailyReportCaches() {
        // 1. Populate both 'inventoryList' and 'dailyReport' caches
        restTemplate.exchange(
                "/inventory/get-all-inventory",
                HttpMethod.GET,
                new HttpEntity<>(authHeaders()),
                RequestRespondInventory.class
        );
        restTemplate.exchange(
                "/inventory/analysis/daily-report",
                HttpMethod.GET,
                new HttpEntity<>(authHeaders()),
                RequestRespondAnalysis.class
        );
        String todayKey = LocalDate.now().toString();

        assertThat(cacheManager.getCache("inventoryList").get("all")).isNotNull();
        assertThat(cacheManager.getCache("dailyReport").get(todayKey)).isNotNull();

        // 2. Register an inbound movement -> must evict both caches
        RequestRespondInbound inboundReq = new RequestRespondInbound();
        inboundReq.setProductSku("SKU-REDIS-001");
        inboundReq.setQuantity(15);
        inboundReq.setLocation("Zone A");
        inboundReq.setDateReceived(new Date());
        inboundReq.setRemarks("Cache eviction test");

        ResponseEntity<RequestRespondInbound> inboundResponse = restTemplate.exchange(
                "/inbound/register-inbound/single-upload",
                HttpMethod.POST,
                new HttpEntity<>(inboundReq, authHeaders()),
                RequestRespondInbound.class
        );

        assertThat(inboundResponse.getStatusCode()).isEqualTo(HttpStatus.OK);
        // 3. Verify both caches were evicted
        assertThat(cacheManager.getCache("inventoryList").get("all")).isNull();
        assertThat(cacheManager.getCache("dailyReport").get(todayKey)).isNull();
    }
}

package com.fikrie.warehub.integration.DataModification;

import com.fikrie.warehub.datatransferobject.RequestRespondInbound;
import com.fikrie.warehub.model.warehouse.Inventory;
import com.fikrie.warehub.model.warehouse.Inbound;
import com.fikrie.warehub.model.auth.Users;
import com.fikrie.warehub.repository.warehouse.InboundRepo;
import com.fikrie.warehub.repository.warehouse.InventoryRepo;
import com.fikrie.warehub.repository.warehouse.OutboundRepo;
import com.fikrie.warehub.repository.auth.UserRepo;
import com.fikrie.warehub.service.JwtService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.resttestclient.TestRestTemplate;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureTestRestTemplate;
import org.springframework.http.*;

import java.util.Date;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "app.jwt.secret-key=dGhpcy1pcy1hLXNlY3JldC1rZXktZm9yLXRlc3RpbmctYXV0aGVudGljYXRpb24taW50ZWdyYXRpb24=",
                "ADMIN_EMAIL=admin@example.com",
                "ADMIN_PASSWORD=adminPassword12345"
        }
)
@AutoConfigureTestRestTemplate
public class InboundDataModificationTest {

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

    private String managerToken;
    private Inventory savedInventory;

    /*I need to delete in these order since inbound and outbound is connected with inventory.
    To be able to delete inventory table, I need to clear all the table related to it.
     */
    @BeforeEach
    void cleanUpDatabase() {
        userRepo.deleteAll();
        inboundRepo.deleteAll();
        outboundRepo.deleteAll();
        inventoryRepo.deleteAll();
        Users manager = new Users();

        manager.setUsername("JohnManager");
        manager.setEmail("manager@example.com");
        manager.setRole("MANAGER");
        userRepo.save(manager);
        this.managerToken = jwtService.generateToken("JohnManager");
        Inventory item = new Inventory();
        item.setName("Camera");
        item.setSku("PWD11007890AP01");
        item.setLocation("Store A");
        item.setCategory("Equipment");
        item.setSupplier("Samsung");
        item.setQuantity(100);
        this.savedInventory = inventoryRepo.save(item);
    }

    @Test
    @DisplayName("End-to-End PUT Inbound: Should successfully update inbound records with real model relations")
    void updateInboundPayloadPersistsInDb() throws Exception {

        Inbound existingInbound = new Inbound();
        existingInbound.setReference("REF-2026-001");
        existingInbound.setDateReceived(new Date());
        existingInbound.setQuantity(50);
        existingInbound.setLocation("Store A");
        existingInbound.setRemarks("Initial batch setup");
        existingInbound.setInventory(savedInventory);
        Inbound savedInboundEntity = inboundRepo.save(existingInbound);
        int targetInboundId = savedInboundEntity.getId();
        RequestRespondInbound requestPayload = new RequestRespondInbound();
        requestPayload.setReference("REF-2026-001");
        requestPayload.setProductSku("PWD11007890AP01");
        requestPayload.setQuantity(500);
        requestPayload.setLocation("Store B");
        requestPayload.setRemarks("Bulk shipment update");
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(managerToken);
        headers.setContentType(MediaType.APPLICATION_JSON);
        HttpEntity<RequestRespondInbound> requestEntity = new HttpEntity<>(requestPayload, headers);
        ResponseEntity<RequestRespondInbound> response = restTemplate.exchange(
                "/inbound/update/" + targetInboundId,
                HttpMethod.PUT,
                requestEntity,
                RequestRespondInbound.class
        );

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().getStatusCode()).isEqualTo(200);
        Inbound verifiedRecord = inboundRepo.findById((long) savedInboundEntity.getId())
                .orElseThrow(() -> new AssertionError("Inbound entity record was missing from database"));
        assertThat(verifiedRecord.getQuantity()).isEqualTo(500);
        assertThat(verifiedRecord.getLocation()).isEqualTo("Store B");
        assertThat(verifiedRecord.getInventory().getSku()).isEqualTo("PWD11007890AP01");
        Inventory verifiedInventory = inventoryRepo.findBySku(verifiedRecord.getInventory().getSku())
                .orElseThrow(() -> new AssertionError("Inventory record was missing from database"));
        assertThat(verifiedInventory.getQuantity()).isEqualTo(550);
    }

    @Test
    @DisplayName("Concurrency Test: Should prevent overselling and duplicate references when 10 inbound requests hit simultaneously")
    void concurrentInboundRequestsPreventOverlapping() throws InterruptedException {
        int threadCount = 10;
        int orderQuantity = 150;
        ExecutorService executor = Executors.newFixedThreadPool(threadCount);
        CountDownLatch startLatch = new CountDownLatch(1);
        CountDownLatch doneLatch = new CountDownLatch(threadCount);
        AtomicInteger successCount = new AtomicInteger(0);
        AtomicInteger conflictCount = new AtomicInteger(0);
        AtomicInteger otherErrorCount = new AtomicInteger(0);
        for (int i = 0; i < threadCount; i++) {
            executor.submit(() -> {
                try {
                    startLatch.await();
                    RequestRespondInbound requestPayload = new RequestRespondInbound();
                    requestPayload.setProductSku("PWD11007890AP01");
                    requestPayload.setQuantity(orderQuantity);
                    requestPayload.setLocation("Store A");
                    HttpHeaders headers = new HttpHeaders();
                    headers.setBearerAuth(managerToken);
                    headers.setContentType(MediaType.APPLICATION_JSON);
                    ResponseEntity<RequestRespondInbound> response = restTemplate.exchange(
                            "/inbound/register",
                            HttpMethod.POST,
                            new HttpEntity<>(requestPayload, headers),
                            RequestRespondInbound.class
                    );

                    if (response.getStatusCode() == HttpStatus.OK) {
                        successCount.incrementAndGet();
                    } else if (response.getStatusCode() == HttpStatus.CONFLICT) {
                        conflictCount.incrementAndGet();
                    } else {
                        otherErrorCount.incrementAndGet();
                    }
                } catch (Exception e) {
                    otherErrorCount.incrementAndGet();
                } finally {
                    doneLatch.countDown();
                }
            });
        }
        startLatch.countDown();
        boolean finished = doneLatch.await(15, TimeUnit.SECONDS);
        executor.shutdown();

        assertThat(finished).isTrue();
        assertThat(otherErrorCount.get()).isZero();
        assertThat(successCount.get()).isEqualTo(10);
        assertThat(conflictCount.get()).isEqualTo(0);
        assertThat(inboundRepo.count()).isEqualTo(10);
        Inventory finalInventory = inventoryRepo.findBySku("PWD11007890AP01")
                .orElseThrow(() -> new AssertionError("Inventory record missing from DB"));
        assertThat(finalInventory.getQuantity()).isEqualTo(1600);
    }
}

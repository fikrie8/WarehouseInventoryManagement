package com.fikrie.warehub.integration.ReportAnalysis;

import com.fikrie.warehub.datatransferobject.CombinationOfInboundOutboundActivityDTO;
import com.fikrie.warehub.datatransferobject.RequestRespondAnalysis;
import com.fikrie.warehub.datatransferobject.TopMoverProjection;
import com.fikrie.warehub.model.warehouse.Inbound;
import com.fikrie.warehub.model.warehouse.Inventory;
import com.fikrie.warehub.model.warehouse.Outbound;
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
import org.springframework.boot.resttestclient.TestRestTemplate;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureTestRestTemplate;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.*;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureTestRestTemplate
public class ReportAnalysisTest {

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
    private String adminToken;
    private String staffUserToken;
    private Date today;
    private String todayStr;

    @BeforeEach
    void cleanUpAndSeedDatabase() {
        userRepo.deleteAll();
        inboundRepo.deleteAll();
        outboundRepo.deleteAll();
        inventoryRepo.deleteAll();

        //Create user, inventory, inbound & outbound.
        //For inventory, create 3 with 2 active and 1 idle with 0 transactions
        this.managerToken = createUser("JohnManager", "manager@email.com","MANAGER","MANAGEMENT");
        this.adminToken = createUser("SuperAdmin", "superAdmin@email.com", "ADMIN", "IT");
        this.staffUserToken = createUser("Jane", "jane@email.com", "USER", "LOGISTIC");
        Inventory savedCamera = createInventory("Camera","SKU-CAM-001","Store A", "Equipment", "Samsung", 100);
        Inventory savedTripod = createInventory("Tripod","SKU-TRI-002","Store B", "Accessories", "Manfrotto", 200);
        Inventory savedBag = createInventory("Camera Bag","SKU-BAG-999","Store C", "Accessories", "Lowepro", 50);
        this.today = new Date();
        this.todayStr = new SimpleDateFormat("yyyy-MM-dd").format(today);

        // Camera: 2 Inbound transactions (total qty 70) + 1 Outbound transaction (total qty 20)
        createInbound("INB-001", today, savedCamera, 30, "Store A");
        createInbound("INB-002", today, savedCamera, 40, "Store A");
        createOutbound("OUT-001", today, savedCamera, 20, "Customer Alpha");

        // Tripod: 1 Inbound transaction (total qty 50), 0 Outbound
        createInbound("INB-003", today, savedTripod, 50, "Store B");
    }

    // =========================================================================
    // 1. SECURITY & ROLE ACCESS TESTS
    // =========================================================================

    @Test
    @DisplayName("GET Analysis (Security): Should return 403 Forbidden for USER role")
    void normalUserCannotAccessAnalysisEndpoints() {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(staffUserToken);
        ResponseEntity<String> response = restTemplate.exchange(
                "/inventory/analysis/daily-report",
                HttpMethod.GET,
                new HttpEntity<>(headers),
                String.class
        );

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
    }

    @Test
    @DisplayName("GET Analysis (Security): Should allow ADMIN role to access analysis endpoints")
    void adminUserCanAccessAnalysisEndpoints() {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(adminToken);
        ResponseEntity<RequestRespondAnalysis> response = restTemplate.exchange(
                "/inventory/analysis/daily-report",
                HttpMethod.GET,
                new HttpEntity<>(headers),
                RequestRespondAnalysis.class
        );

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().getStatusCode()).isEqualTo(200);
    }

    // =========================================================================
    // 2. DAILY REPORT END-TO-END TEST
    // =========================================================================

    @Test
    @DisplayName("End-to-End GET Daily Report: Should return only active items (2 of 3) with merged inbound & outbound totals")
    void dailyReportReturnsOnlyActiveItemsWithMergedStats() {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(managerToken);
        ResponseEntity<RequestRespondAnalysis> response = restTemplate.exchange(
                "/inventory/analysis/daily-report?date=" + todayStr,
                HttpMethod.GET,
                new HttpEntity<>(headers),
                RequestRespondAnalysis.class
        );

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isNotNull();
        List<CombinationOfInboundOutboundActivityDTO> dailyReport = response.getBody().getDailyReport();
        assertThat(response.getBody().getStatusCode()).isEqualTo(200);
        // Only 2 active SKUs should be returned (idle SKU-BAG-999 excluded)
        assertThat(dailyReport).hasSize(2);
        for (CombinationOfInboundOutboundActivityDTO item : dailyReport) {
            if ("SKU-CAM-001".equals(item.getSku())) {
                assertThat(item.getInboundTransactions()).isEqualTo(2);
                assertThat(item.getInboundQuantity()).isEqualTo(70);
                assertThat(item.getOutboundTransactions()).isEqualTo(1);
                assertThat(item.getOutboundQuantity()).isEqualTo(20);
            } else if ("SKU-TRI-002".equals(item.getSku())) {
                assertThat(item.getInboundTransactions()).isEqualTo(1);
                assertThat(item.getInboundQuantity()).isEqualTo(50);
                assertThat(item.getOutboundTransactions()).isEqualTo(0);
                assertThat(item.getOutboundQuantity()).isEqualTo(0);
            } else {
                throw new AssertionError("Unexpected SKU found in daily report: " + item.getSku());
            }
        }
    }

    // =========================================================================
    // 3. TOP INBOUND & OUTBOUND REPORTS END-TO-END TESTS
    // =========================================================================

    @Test
    @DisplayName("End-to-End GET Top Inbound: Should rank items by highest transaction count")
    void topInboundRankedByTransactionCount() {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(managerToken);
        String url = String.format("/inventory/analysis/top-inbound?limit=5&startDate=%s&endDate=%s", todayStr, todayStr);
        ResponseEntity<RequestRespondAnalysis> response = restTemplate.exchange(
                url,
                HttpMethod.GET,
                new HttpEntity<>(headers),
                RequestRespondAnalysis.class
        );

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isNotNull();
        List<TopMoverProjection> topInbound = response.getBody().getTopInboundReport();
        assertThat(topInbound).hasSize(2);

            assertThat(topInbound.get(0).getSku()).isEqualTo("SKU-CAM-001");
            assertThat(topInbound.get(0).getTransactionCount()).isEqualTo(2);
            assertThat(topInbound.get(0).getTotalQuantity()).isEqualTo(70);

            assertThat(topInbound.get(1).getSku()).isEqualTo("SKU-TRI-002");
            assertThat(topInbound.get(1).getTransactionCount()).isEqualTo(1);
            assertThat(topInbound.get(1).getTotalQuantity()).isEqualTo(50);
    }

    @Test
    @DisplayName("End-to-End GET Top Outbound: Should return outbound movers filtered by date range")
    void topOutboundWithOptionalDateRange() {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(managerToken);
        String url = String.format("/inventory/analysis/top-outbound?limit=10&startDate=%s&endDate=%s", todayStr, todayStr);
        ResponseEntity<RequestRespondAnalysis> response = restTemplate.exchange(
                url,
                HttpMethod.GET,
                new HttpEntity<>(headers),
                RequestRespondAnalysis.class
        );

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isNotNull();
        List<TopMoverProjection> topOutbound = response.getBody().getTopOutboundReport();
        assertThat(topOutbound).hasSize(1);
        for(TopMoverProjection outbound :topOutbound) {
            if(outbound.getSku().equals("SKU-CAM-001")) {
                assertThat(outbound.getTransactionCount()).isEqualTo(1);
                assertThat(outbound.getTotalQuantity()).isEqualTo(20);
            } else {
                throw new AssertionError("Unexpected SKU found in top outbound report: " + outbound.getSku());
            }
        }
    }

    @Test
    @DisplayName("GET Top Inbound (Negative Case): Should return 400 Bad Request when startDate or endDate is missing")
    void topInboundWithoutDatesReturnsBadRequest() {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(managerToken);
        ResponseEntity<RequestRespondAnalysis> response = restTemplate.exchange(
                "/inventory/analysis/top-inbound?limit=5",
                HttpMethod.GET,
                new HttpEntity<>(headers),
                RequestRespondAnalysis.class
        );

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().getMessage()).contains("Both startDate and endDate are required");
    }

    @Test
    @DisplayName("GET Top Outbound (Negative Case): Should return 400 Bad Request when startDate or endDate is missing")
    void topOutboundWithoutDatesReturnsBadRequest() {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(managerToken);
        ResponseEntity<RequestRespondAnalysis> response = restTemplate.exchange(
                "/inventory/analysis/top-outbound?limit=10",
                HttpMethod.GET,
                new HttpEntity<>(headers),
                RequestRespondAnalysis.class
        );

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().getMessage()).contains("Both startDate and endDate are required");
    }

    // =========================================================================
    // Instead of having to keep setting the value for inbound/outbound. I create this method instead.
    // =========================================================================

    private String createUser(String username, String email, String role, String department) {
        Users manager = new Users();
        manager.setUsername(username);
        manager.setEmail(email);
        manager.setRole(role);
        manager.setDepartment(department);
        userRepo.save(manager);
        return jwtService.generateToken(username);
    }

    private Inventory createInventory(String name, String sku, String location, String category, String supplier, int quantity) {
        Inventory inventory = new Inventory();
        inventory.setName(name);
        inventory.setSku(sku);
        inventory.setLocation(location);
        inventory.setCategory(category);
        inventory.setSupplier(supplier);
        inventory.setQuantity(quantity);
        return inventoryRepo.save(inventory);
    }

    private void createInbound(String ref, Date date, Inventory inv, int quantity, String location) {
        Inbound inbound = new Inbound();
        inbound.setReference(ref);
        inbound.setDateReceived(date);
        inbound.setInventory(inv);
        inbound.setQuantity(quantity);
        inbound.setLocation(location);
        inboundRepo.save(inbound);
    }
    private void createOutbound(String ref, Date date, Inventory inv, int quantity, String destination) {
        Outbound outbound = new Outbound();
        outbound.setReference(ref);
        outbound.setDateShipped(date);
        outbound.setInventory(inv);
        outbound.setQuantity(quantity);
        outbound.setDestination(destination);
        outboundRepo.save(outbound);
    }
}
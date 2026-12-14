package com.fikrie.warehub.integration.DataModification;

import com.fikrie.warehub.datatransferobject.RequestRespondInbound;
import com.fikrie.warehub.model.auth.Users;
import com.fikrie.warehub.model.warehouse.Inbound;
import com.fikrie.warehub.model.warehouse.Inventory;
import com.fikrie.warehub.repository.auth.UserRepo;
import com.fikrie.warehub.repository.warehouse.InboundRepo;
import com.fikrie.warehub.repository.warehouse.InventoryRepo;
import com.fikrie.warehub.repository.warehouse.OutboundRepo;
import com.fikrie.warehub.service.JwtService;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.TestRestTemplate;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureTestRestTemplate;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.*;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;

import java.io.ByteArrayOutputStream;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureTestRestTemplate
public class InboundBulkRegistrationTest {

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

    /* Need to delete inbound & outbound before able to delete inventory */
    @BeforeEach
    void setUpDatabase() {
        userRepo.deleteAll();
        inboundRepo.deleteAll();
        outboundRepo.deleteAll();
        inventoryRepo.deleteAll();

        Inventory item1 = new Inventory();
        item1.setSku("SKU-BULK-001");
        item1.setCategory("Electronics");
        item1.setName("Wireless Mouse");
        item1.setLocation("Store A");
        item1.setQuantity(50);
        item1.setSupplier("Logitech");
        inventoryRepo.save(item1);

        Inventory item2 = new Inventory();
        item2.setSku("SKU-BULK-002");
        item2.setCategory("Electronics");
        item2.setName("Mechanical Keyboard");
        item2.setLocation("Store B");
        item2.setQuantity(30);
        item2.setSupplier("Keychron");
        inventoryRepo.save(item2);
    }

    private byte[] createTestExcelFile(String scenario) throws Exception {
        try (Workbook workbook = new XSSFWorkbook();
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Sheet sheet = workbook.createSheet("Inbound");

            // Row 0: Title row (skipped when headerIndex = 1)
            Row titleRow = sheet.createRow(0);
            titleRow.createCell(0).setCellValue("Warehouse Inbound Report");

            // Row 1: Column Headers matching EXCEL_TEMPLATES.INBOUND (skipped when headerIndex = 1)
            Row headerRow = sheet.createRow(1);
            headerRow.createCell(0).setCellValue("No");
            headerRow.createCell(1).setCellValue("InboundID");
            headerRow.createCell(2).setCellValue("Reference");
            headerRow.createCell(3).setCellValue("DateReceived");
            headerRow.createCell(4).setCellValue("SKU");
            headerRow.createCell(5).setCellValue("Quantity");
            headerRow.createCell(6).setCellValue("Location");
            headerRow.createCell(7).setCellValue("Remarks");

            // Row 2: Valid Item 1
            Row row1 = sheet.createRow(2);
            row1.createCell(0).setCellValue(1);
            row1.createCell(1).setBlank();
            row1.createCell(2).setCellValue("REF-IN-001");
            row1.createCell(3).setCellValue("2026-12-14");
            row1.createCell(4).setCellValue("SKU-BULK-001");
            row1.createCell(5).setCellValue(20);
            row1.createCell(6).setCellValue("Store A");
            row1.createCell(7).setCellValue("Restock batch 1");

            // Row 3: Valid Item 2 (or scenario variation)
            Row row2 = sheet.createRow(3);
            row2.createCell(0).setCellValue(2);
            row2.createCell(1).setBlank();
            row2.createCell(2).setBlank(); // Tests auto-generated reference
            row2.createCell(3).setBlank(); // Tests default current date
            row2.createCell(4).setCellValue("SKU-BULK-002");

            if (scenario.equals("INVALID_TEXT")) {
                row2.createCell(5).setCellValue("NOT_A_NUMBER");
            } else {
                row2.createCell(5).setCellValue(15);
            }

            if (scenario.equals("LOCATION_MISMATCH")) {
                row2.createCell(6).setCellValue("Store A"); // Wrong location for SKU-BULK-002 (belongs in Store B)
            } else {
                row2.createCell(6).setCellValue("Store B");
            }

            row2.createCell(7).setCellValue("Restock batch 2");
            workbook.write(out);

            return out.toByteArray();
        }
    }

    @Test
    @DisplayName("POST Bulk Inbound: Should parse Excel file, skip header rows, save records, and increase inventory stock")
    void validExcelFileSavesAllInboundsAndUpdatesStock() throws Exception {
        Users manager = new Users();
        manager.setUsername("BulkManager");
        manager.setEmail("bulkmanager@example.com");
        manager.setRole("MANAGER");
        userRepo.save(manager);
        String token = jwtService.generateToken(manager);

        byte[] excelBytes = createTestExcelFile("VALID");
        ByteArrayResource fileResource = new ByteArrayResource(excelBytes) {
            @Override
            public String getFilename() {
                return "inbound_batch.xlsx";
            }
        };

        MultiValueMap<String, Object> body = new LinkedMultiValueMap<>();
        body.add("file", fileResource);
        body.add("headerIndex", "1");

        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);
        headers.setContentType(MediaType.MULTIPART_FORM_DATA);

        ResponseEntity<RequestRespondInbound> response = restTemplate.exchange(
                "/inbound/register-inbound/bulk-upload",
                HttpMethod.POST,
                new HttpEntity<>(body, headers),
                RequestRespondInbound.class
        );

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().getStatusCode()).isEqualTo(200);

        List<Inbound> savedInbounds = inboundRepo.findAll();
        assertThat(savedInbounds).hasSize(2);
        assertThat(savedInbounds.stream().anyMatch(i -> i.getReference().equals("REF-IN-001"))).isTrue();
        assertThat(savedInbounds.stream().anyMatch(i -> i.getReference().startsWith("INBOUND-"))).isTrue();

        // Verify inventory quantities increased (50 + 20 = 70, 30 + 15 = 45)
        assertThat(inventoryRepo.findBySku("SKU-BULK-001").orElseThrow().getQuantity()).isEqualTo(70);
        assertThat(inventoryRepo.findBySku("SKU-BULK-002").orElseThrow().getQuantity()).isEqualTo(45);
    }

    @Test
    @DisplayName("POST Bulk Inbound (Negative Case): Should rollback entire batch if any row has invalid quantity text")
    void corruptedRowRollsBackEntireTransaction() throws Exception {
        Users manager = new Users();
        manager.setUsername("BulkManager");
        manager.setEmail("bulkmanager@example.com");
        manager.setRole("MANAGER");
        userRepo.save(manager);
        String token = jwtService.generateToken(manager);

        byte[] invalidExcelBytes = createTestExcelFile("INVALID_TEXT");
        ByteArrayResource fileResource = new ByteArrayResource(invalidExcelBytes) {
            @Override
            public String getFilename() {
                return "corrupted_inbound.xlsx";
            }
        };

        MultiValueMap<String, Object> body = new LinkedMultiValueMap<>();
        body.add("file", fileResource);
        body.add("headerIndex", "1");

        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);
        headers.setContentType(MediaType.MULTIPART_FORM_DATA);

        ResponseEntity<RequestRespondInbound> response = restTemplate.exchange(
                "/inbound/register-inbound/bulk-upload",
                HttpMethod.POST,
                new HttpEntity<>(body, headers),
                RequestRespondInbound.class
        );

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(inboundRepo.findAll()).isEmpty();
        assertThat(inventoryRepo.findBySku("SKU-BULK-001").orElseThrow().getQuantity()).isEqualTo(50);
        assertThat(inventoryRepo.findBySku("SKU-BULK-002").orElseThrow().getQuantity()).isEqualTo(30);
    }

    @Test
    @DisplayName("POST Bulk Inbound (Negative Case): Should rollback entire batch when SKU location mismatches")
    void locationMismatchRollsBackEntireTransaction() throws Exception {
        Users manager = new Users();
        manager.setUsername("BulkManager");
        manager.setEmail("bulkmanager@example.com");
        manager.setRole("MANAGER");
        userRepo.save(manager);
        String token = jwtService.generateToken(manager);

        byte[] mismatchExcelBytes = createTestExcelFile("LOCATION_MISMATCH");
        ByteArrayResource fileResource = new ByteArrayResource(mismatchExcelBytes) {
            @Override
            public String getFilename() { return "mismatch_inbound.xlsx"; }
        };
        MultiValueMap<String, Object> body = new LinkedMultiValueMap<>();
        body.add("file", fileResource);
        body.add("headerIndex", "1");
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);
        headers.setContentType(MediaType.MULTIPART_FORM_DATA);
        ResponseEntity<RequestRespondInbound> response = restTemplate.exchange(
                "/inbound/register-inbound/bulk-upload",
                HttpMethod.POST,
                new HttpEntity<>(body, headers),
                RequestRespondInbound.class
        );
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(inboundRepo.findAll()).isEmpty();
        assertThat(inventoryRepo.findBySku("SKU-BULK-001").orElseThrow().getQuantity()).isEqualTo(50);
        assertThat(inventoryRepo.findBySku("SKU-BULK-002").orElseThrow().getQuantity()).isEqualTo(30);
    }
}
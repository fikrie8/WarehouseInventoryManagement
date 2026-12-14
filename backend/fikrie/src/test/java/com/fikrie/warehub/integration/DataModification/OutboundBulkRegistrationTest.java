package com.fikrie.warehub.integration.DataModification;

import com.fikrie.warehub.datatransferobject.RequestRespondOutbound;
import com.fikrie.warehub.model.auth.Users;
import com.fikrie.warehub.model.warehouse.Inventory;
import com.fikrie.warehub.model.warehouse.Outbound;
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
public class OutboundBulkRegistrationTest {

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
            Sheet sheet = workbook.createSheet("Outbound");

            // Row 0: Title row (skipped when headerIndex = 1)
            Row titleRow = sheet.createRow(0);
            titleRow.createCell(0).setCellValue("Warehouse Outbound Report");

            // Row 1: Column Headers matching EXCEL_TEMPLATES.OUTBOUND (skipped when headerIndex = 1)
            Row headerRow = sheet.createRow(1);
            headerRow.createCell(0).setCellValue("No");
            headerRow.createCell(1).setCellValue("OutboundID");
            headerRow.createCell(2).setCellValue("Reference");
            headerRow.createCell(3).setCellValue("DateShipped");
            headerRow.createCell(4).setCellValue("SKU");
            headerRow.createCell(5).setCellValue("Quantity");
            headerRow.createCell(6).setCellValue("Destination");
            headerRow.createCell(7).setCellValue("Remarks");

            // Row 2: Valid Item 1
            Row row1 = sheet.createRow(2);
            row1.createCell(0).setCellValue(1);
            row1.createCell(1).setBlank();
            row1.createCell(2).setCellValue("REF-OUT-001");
            row1.createCell(3).setCellValue("2026-12-14");
            row1.createCell(4).setCellValue("SKU-BULK-001");
            row1.createCell(5).setCellValue(15);
            row1.createCell(6).setCellValue("Client KL");
            row1.createCell(7).setCellValue("Order 1");

            // Row 3: Valid Item 2 (or scenario variation)
            Row row2 = sheet.createRow(3);
            row2.createCell(0).setCellValue(2);
            row2.createCell(1).setBlank();
            row2.createCell(2).setBlank(); // Tests auto-generated reference
            row2.createCell(3).setBlank(); // Tests default current date

            if (scenario.equals("UNKNOWN_SKU")) {
                row2.createCell(4).setCellValue("SKU-DOES-NOT-EXIST");
            } else {
                row2.createCell(4).setCellValue("SKU-BULK-002");
            }

            if (scenario.equals("INVALID_TEXT")) {
                row2.createCell(5).setCellValue("NOT_A_NUMBER");
            } else if (scenario.equals("INSUFFICIENT_STOCK")) {
                row2.createCell(5).setCellValue(999); // Exceeds available 30 -> skipped via continue
            } else {
                row2.createCell(5).setCellValue(10);
            }

            row2.createCell(6).setCellValue("Client Penang");
            row2.createCell(7).setCellValue("Order 2");
            workbook.write(out);

            return out.toByteArray();
        }
    }

    @Test
    @DisplayName("POST Bulk Outbound: Should parse Excel file, skip header rows, save records, and deduct inventory stock")
    void validExcelFileSavesAllOutboundsAndDeductsStock() throws Exception {
        Users worker = new Users();
        worker.setUsername("BulkWorker");
        worker.setEmail("bulkworker@example.com");
        worker.setRole("USER");
        userRepo.save(worker);
        String token = jwtService.generateToken(worker);

        byte[] excelBytes = createTestExcelFile("VALID");
        ByteArrayResource fileResource = new ByteArrayResource(excelBytes) {
            @Override
            public String getFilename() {
                return "outbound_batch.xlsx";
            }
        };

        MultiValueMap<String, Object> body = new LinkedMultiValueMap<>();
        body.add("file", fileResource);
        body.add("headerIndex", "1");

        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);
        headers.setContentType(MediaType.MULTIPART_FORM_DATA);

        ResponseEntity<RequestRespondOutbound> response = restTemplate.exchange(
                "/outbound/register-outbound/bulk-upload",
                HttpMethod.POST,
                new HttpEntity<>(body, headers),
                RequestRespondOutbound.class
        );

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().getStatusCode()).isEqualTo(200);

        List<Outbound> savedOutbounds = outboundRepo.findAll();
        assertThat(savedOutbounds).hasSize(2);
        assertThat(savedOutbounds.stream().anyMatch(o -> o.getReference().equals("REF-OUT-001"))).isTrue();
        assertThat(savedOutbounds.stream().anyMatch(o -> o.getReference().startsWith("OUTBOUND-"))).isTrue();

        // Verify inventory quantities decreased (50 - 15 = 35, 30 - 10 = 20)
        assertThat(inventoryRepo.findBySku("SKU-BULK-001").orElseThrow().getQuantity()).isEqualTo(35);
        assertThat(inventoryRepo.findBySku("SKU-BULK-002").orElseThrow().getQuantity()).isEqualTo(20);
    }

    @Test
    @DisplayName("POST Bulk Outbound: Should skip rows exceeding available stock while persisting valid rows")
    void insufficientStockRowIsSkippedWhileValidRowSaves() throws Exception {
        Users worker = new Users();
        worker.setUsername("BulkWorker");
        worker.setEmail("bulkworker@example.com");
        worker.setRole("USER");
        userRepo.save(worker);
        String token = jwtService.generateToken(worker);

        byte[] excelBytes = createTestExcelFile("INSUFFICIENT_STOCK");
        ByteArrayResource fileResource = new ByteArrayResource(excelBytes) {
            @Override
            public String getFilename() {
                return "partial_outbound.xlsx";
            }
        };

        MultiValueMap<String, Object> body = new LinkedMultiValueMap<>();
        body.add("file", fileResource);
        body.add("headerIndex", "1");

        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);
        headers.setContentType(MediaType.MULTIPART_FORM_DATA);

        ResponseEntity<RequestRespondOutbound> response = restTemplate.exchange(
                "/outbound/register-outbound/bulk-upload",
                HttpMethod.POST,
                new HttpEntity<>(body, headers),
                RequestRespondOutbound.class
        );

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        // Only Row 1 saved; Row 2 (999 units) was skipped
        assertThat(outboundRepo.findAll()).hasSize(1);
        assertThat(inventoryRepo.findBySku("SKU-BULK-001").orElseThrow().getQuantity()).isEqualTo(35);
        assertThat(inventoryRepo.findBySku("SKU-BULK-002").orElseThrow().getQuantity()).isEqualTo(30);
    }

    @Test
    @DisplayName("POST Bulk Outbound (Negative Case): Should rollback entire batch if any row has invalid quantity text")
    void corruptedRowRollsBackEntireTransaction() throws Exception {
        Users worker = new Users();
        worker.setUsername("BulkWorker");
        worker.setEmail("bulkworker@example.com");
        worker.setRole("USER");
        userRepo.save(worker);
        String token = jwtService.generateToken(worker);
        byte[] invalidExcelBytes = createTestExcelFile("INVALID_TEXT");
        ByteArrayResource fileResource = new ByteArrayResource(invalidExcelBytes) {
            @Override
            public String getFilename() {
                return "corrupted_outbound.xlsx";
            }
        };
        MultiValueMap<String, Object> body = new LinkedMultiValueMap<>();
        body.add("file", fileResource);
        body.add("headerIndex", "1");
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);
        headers.setContentType(MediaType.MULTIPART_FORM_DATA);
        ResponseEntity<RequestRespondOutbound> response = restTemplate.exchange(
                "/outbound/register-outbound/bulk-upload",
                HttpMethod.POST,
                new HttpEntity<>(body, headers),
                RequestRespondOutbound.class
        );
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(outboundRepo.findAll()).isEmpty();
        assertThat(inventoryRepo.findBySku("SKU-BULK-001").orElseThrow().getQuantity()).isEqualTo(50);
        assertThat(inventoryRepo.findBySku("SKU-BULK-002").orElseThrow().getQuantity()).isEqualTo(30);
    }
}

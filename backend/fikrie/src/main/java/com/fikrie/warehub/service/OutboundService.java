package com.fikrie.warehub.service;

import com.fikrie.warehub.datatransferobject.RequestRespondOutbound;
import com.fikrie.warehub.exception.ResourceNotFoundException;
import com.fikrie.warehub.model.warehouse.Inventory;
import com.fikrie.warehub.model.warehouse.Outbound;
import com.fikrie.warehub.repository.warehouse.InventoryRepo;
import com.fikrie.warehub.repository.warehouse.OutboundRepo;
import com.fikrie.warehub.util.ExcelHelper;
import jakarta.transaction.Transactional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Caching;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.InputStream;
import java.text.SimpleDateFormat;
import java.util.*;

@Service
@Slf4j
@RequiredArgsConstructor
public class OutboundService {

    private final OutboundRepo outboundRepo;
    private final InventoryRepo inventoryRepo;

    public RequestRespondOutbound getOutboundByReference(String requestOutboundReference) {
        RequestRespondOutbound requestRespondOutbound = new RequestRespondOutbound();
        Outbound outbound = outboundRepo.findByReference(requestOutboundReference)
                .orElseThrow(() -> new ResourceNotFoundException("getOutboundByReference failed: Outbound not found by Reference: " + requestOutboundReference));
        requestRespondOutbound.setReference(outbound.getReference());
        requestRespondOutbound.setDateShipped(outbound.getDateShipped());
        requestRespondOutbound.setProductSku(outbound.getInventory().getSku());
        requestRespondOutbound.setQuantity(outbound.getQuantity());
        requestRespondOutbound.setDestination(outbound.getDestination());
        requestRespondOutbound.setRemarks(outbound.getRemarks());
        requestRespondOutbound.setStatusCode(200);
        requestRespondOutbound.setMessage("Outbound with reference : " + requestOutboundReference + " found successfully");

        return requestRespondOutbound;
    }

    public RequestRespondOutbound getOutboundBySku(String requestOutboundSku) {
        RequestRespondOutbound requestRespondOutbound = new RequestRespondOutbound();
        List<Outbound> listOfOutbounds = outboundRepo.findByInventorySku(requestOutboundSku);
        if(listOfOutbounds.isEmpty()) {
            throw new ResourceNotFoundException("getOutboundBySku failed: Outbounds not found by Sku: " + requestOutboundSku);
        }
        requestRespondOutbound.setListOfOutbound(listOfOutbounds);
        requestRespondOutbound.setStatusCode(200);
        requestRespondOutbound.setMessage("Outbound with product_sku : " + requestOutboundSku + " found successfully");

        return requestRespondOutbound;
    }

    public RequestRespondOutbound getAllOutbound() {
        RequestRespondOutbound requestRespondOutbound = new RequestRespondOutbound();
        List<Outbound> listOfOutbounds = outboundRepo.findAll();
        if(listOfOutbounds.isEmpty()) {
            throw new ResourceNotFoundException("getAllOutbound failed: No outbounds record is found in the system");
        }
        requestRespondOutbound.setListOfOutbound(listOfOutbounds);
        requestRespondOutbound.setStatusCode(200);
        requestRespondOutbound.setMessage("All outbound found successfully");

        return requestRespondOutbound;
    }

    @Transactional
    @Caching(evict = {
            @CacheEvict(value = "inventoryList", key = "'all'"),
            @CacheEvict(value = "dailyReport", allEntries = true)
    })
    public RequestRespondOutbound registerOutbound(RequestRespondOutbound outboundRegistrationRequest) {
        RequestRespondOutbound requestRespondOutbound = new RequestRespondOutbound();
        if(outboundRegistrationRequest.getQuantity() <= 0) {
            throw new DataIntegrityViolationException("registerOutbound failed: Outbound quantity cannot be lower than or equal to 0");
        }
        Inventory inventory = inventoryRepo.findAndLockBySku(outboundRegistrationRequest.getProductSku())
                .orElseThrow(() -> new ResourceNotFoundException("registerOutBound failed: Inventory not found by Sku: " + outboundRegistrationRequest.getProductSku()));
        if(inventory.getQuantity() < outboundRegistrationRequest.getQuantity()) {
            throw new DataIntegrityViolationException("registerOutbound failed: Insufficient stock available in inventory");
        }
        Outbound outbound = new Outbound();
        if(Objects.nonNull(outboundRegistrationRequest.getReference()) && !outboundRegistrationRequest.getReference().isEmpty()) {
            outbound.setReference(outboundRegistrationRequest.getReference());
        } else {
            String referenceTicket = "OUTBOUND-" + System.currentTimeMillis() + "-" + UUID.randomUUID().toString().toUpperCase().substring(0,8);
            outbound.setReference(referenceTicket);
        }
        if(Objects.nonNull(outboundRegistrationRequest.getDateShipped())) {
            outbound.setDateShipped(outboundRegistrationRequest.getDateShipped());
        } else {
            outbound.setDateShipped(new Date());
        }
        outbound.setInventory(inventory);
        outbound.setQuantity(outboundRegistrationRequest.getQuantity());
        outbound.setDestination(outboundRegistrationRequest.getDestination());
        outbound.setRemarks(outboundRegistrationRequest.getRemarks());
        Outbound outboundRegistered = outboundRepo.save(outbound);
        inventory.setQuantity(inventory.getQuantity() - outboundRegistered.getQuantity());
        requestRespondOutbound.setStatusCode(200);
        requestRespondOutbound.setMessage("Outbound has been registered successfully");

        return requestRespondOutbound;
    }

    @Transactional
    @Caching(evict = {
            @CacheEvict(value = "inventoryList", key = "'all'"),
            @CacheEvict(value = "dailyReport", allEntries = true)
    })
    public RequestRespondOutbound bulkRegisterOutbound(MultipartFile file, int header) {
        List<Outbound> outboundList = new ArrayList<>();
        RequestRespondOutbound requestRespondOutbound = new RequestRespondOutbound();
        SimpleDateFormat dateFormat = new SimpleDateFormat("yyyy-MM-dd");

        try (InputStream inputStream = file.getInputStream();
             Workbook workbook = new XSSFWorkbook(inputStream)) {

            Sheet sheet = workbook.getSheetAt(0);
            for (Row row : sheet) {
                if(row.getRowNum() <= header) {
                    continue;
                }

                // Matches EXCEL_TEMPLATES.OUTBOUND:
                // 0: No | 1: OutboundID (ignored) | 2: Reference | 3: DateShipped | 4: SKU | 5: Quantity | 6: Destination | 7: Remarks
                String reference = ExcelHelper.getCleanCellValue(row.getCell(2));
                String dateStr = ExcelHelper.getCleanCellValue(row.getCell(3));
                String sku = ExcelHelper.getCleanCellValue(row.getCell(4));
                String quantityStr = ExcelHelper.getCleanCellValue(row.getCell(5));
                String destination = ExcelHelper.getCleanCellValue(row.getCell(6));
                String remarks = ExcelHelper.getCleanCellValue(row.getCell(7));

                if(sku.isEmpty() || quantityStr.isEmpty() || destination.isEmpty()) {
                    continue;
                }

                Inventory inventory = inventoryRepo.findAndLockBySku(sku)
                        .orElseThrow(() -> new ResourceNotFoundException("bulkRegisterOutbound failed: Inventory not found by Sku: " + sku));

                int quantity = Integer.parseInt(quantityStr);
                if(quantity <= 0 || quantity > inventory.getQuantity()) {
                    continue;
                }

                Outbound outbound = new Outbound();
                if(!reference.isEmpty()) {
                    outbound.setReference(reference);
                } else {
                    String referenceTicket = "OUTBOUND-" + System.currentTimeMillis() + "-" + UUID.randomUUID().toString().toUpperCase().substring(0, 8);
                    outbound.setReference(referenceTicket);
                }

                if(!dateStr.isEmpty()) {
                    outbound.setDateShipped(dateFormat.parse(dateStr));
                } else {
                    outbound.setDateShipped(new Date());
                }

                outbound.setInventory(inventory);
                outbound.setQuantity(quantity);
                outbound.setDestination(destination);
                outbound.setRemarks(remarks);
                inventory.setQuantity(inventory.getQuantity() - quantity);
                outboundList.add(outbound);
            }

            if(!outboundList.isEmpty()) {
                List<Outbound> savedOutbounds = outboundRepo.saveAll(outboundList);
                requestRespondOutbound.setListOfOutbound(savedOutbounds);
                requestRespondOutbound.setStatusCode(200);
                requestRespondOutbound.setMessage("Outbound batch has been registered successfully");
            }
        } catch (Exception e) {
            log.error("bulkRegisterOutbound failed for file: " + file.getOriginalFilename() + ", : " + e);
            throw new DataIntegrityViolationException("bulkRegisterOutbound failed: due to file parsing or data constraints: " + e.getMessage());
        }
        return requestRespondOutbound;
    }

    @Transactional
    @Caching(evict = {
            @CacheEvict(value = "inventoryList", key = "'all'"),
            @CacheEvict(value = "dailyReport", allEntries = true)
    })
    public RequestRespondOutbound updateOutbound(Long outboundId, RequestRespondOutbound requestUpdateOutbound) {
        RequestRespondOutbound requestRespondOutbound = new RequestRespondOutbound();
        if(requestUpdateOutbound.getQuantity() <= 0) {
            throw new DataIntegrityViolationException("updateOutbound failed: Outbound quantity cannot be lower than or equals to 0");
        }
        Outbound outbound = outboundRepo.findById(outboundId)
                .orElseThrow(() -> new ResourceNotFoundException("updateOutbound failed: Outbound not found by Id: " + outboundId));
        Inventory oldInventory = inventoryRepo.findAndLockById(outbound.getInventory().getId())
                .orElseThrow(() -> new ResourceNotFoundException("updateOutbound failed: Original inventory not found"));
        oldInventory.setQuantity(oldInventory.getQuantity() + outbound.getQuantity());
        Inventory targetInventory = oldInventory;
        if(Objects.nonNull(requestUpdateOutbound.getProductSku())
                && !requestUpdateOutbound.getProductSku().isEmpty()
                && !requestUpdateOutbound.getProductSku().equals(oldInventory.getSku())) {
            targetInventory = inventoryRepo.findAndLockBySku(requestUpdateOutbound.getProductSku())
                    .orElseThrow(() -> new ResourceNotFoundException("updateOutbound failed: Inventory not found by SKU: " + requestUpdateOutbound.getProductSku()));
        }
        outbound = getOutboundFields(requestUpdateOutbound, outbound, targetInventory);
        outboundRepo.save(outbound);
        targetInventory.setQuantity(targetInventory.getQuantity() - outbound.getQuantity());
        requestRespondOutbound.setStatusCode(200);
        requestRespondOutbound.setMessage("Outbound updated successfully");

        return requestRespondOutbound;
    }

    @Transactional
    @Caching(evict = {
            @CacheEvict(value = "inventoryList", key = "'all'"),
            @CacheEvict(value = "dailyReport", allEntries = true)
    })
    public RequestRespondOutbound deleteOutbound(Long requestOutboundById) {
        RequestRespondOutbound requestRespondOutbound = new RequestRespondOutbound();
        Outbound outbound = outboundRepo.findById(requestOutboundById)
                .orElseThrow(() -> new ResourceNotFoundException("deleteOutbound failed: Outbound not found by Id: " + requestOutboundById));
        Inventory inventory = inventoryRepo.findAndLockById(outbound.getInventory().getId())
                .orElseThrow(() -> new ResourceNotFoundException(("deleteOutbound failed: Inventory not found from id")));
        int outboundQuantity = outbound.getQuantity();
        outboundRepo.deleteById(requestOutboundById);
        inventory.setQuantity(inventory.getQuantity() + outboundQuantity);
        requestRespondOutbound.setStatusCode(200);
        requestRespondOutbound.setMessage("Outbound successfully deleted");

        return requestRespondOutbound;
    }

    private Outbound getOutboundFields(RequestRespondOutbound requestUpdateOutbound, Outbound outbound, Inventory inventory) {
        if (Objects.nonNull(requestUpdateOutbound.getReference()) && !requestUpdateOutbound.getReference().isEmpty()) {
            outbound.setReference(requestUpdateOutbound.getReference());
        }
        if (Objects.nonNull(requestUpdateOutbound.getDateShipped())) {
            outbound.setDateShipped(requestUpdateOutbound.getDateShipped());
        }
        if (Objects.nonNull(inventory.getSku())) {
            outbound.setInventory(inventory);
        }
        if (requestUpdateOutbound.getQuantity() > 0) {
            Inventory currentInventory = outbound.getInventory();
            if (requestUpdateOutbound.getQuantity() > currentInventory.getQuantity()) {
                throw new DataIntegrityViolationException("getOutboundFields failed: Outbound quantity cannot exceed inventory quantity");
            }
            outbound.setQuantity(requestUpdateOutbound.getQuantity());
        }
        if (Objects.nonNull(requestUpdateOutbound.getDestination()) && !requestUpdateOutbound.getDestination().isEmpty()) {
            outbound.setDestination(requestUpdateOutbound.getDestination());
        }
        if (Objects.nonNull(requestUpdateOutbound.getRemarks()) && !requestUpdateOutbound.getRemarks().isEmpty()) {
            outbound.setRemarks(requestUpdateOutbound.getRemarks());
        }

        return outbound;
    }
}

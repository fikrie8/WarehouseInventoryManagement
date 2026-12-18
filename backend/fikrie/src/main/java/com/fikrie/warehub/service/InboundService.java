package com.fikrie.warehub.service;

import com.fikrie.warehub.datatransferobject.RequestRespondInbound;
import com.fikrie.warehub.exception.ResourceNotFoundException;
import com.fikrie.warehub.model.warehouse.Inbound;
import com.fikrie.warehub.model.warehouse.Inventory;
import com.fikrie.warehub.repository.warehouse.InboundRepo;
import com.fikrie.warehub.repository.warehouse.InventoryRepo;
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
public class InboundService {

    private final InboundRepo inboundRepo;
    private final InventoryRepo inventoryRepo;

    public RequestRespondInbound getInboundByReference(String requestInboundReference) {
        RequestRespondInbound requestRespondInbound = new RequestRespondInbound();
        Inbound inbound = inboundRepo.findByReference(requestInboundReference)
                    .orElseThrow(() -> new ResourceNotFoundException("getInboundByReference failed: Inbound not found by Reference: " + requestInboundReference));
        requestRespondInbound.setReference(inbound.getReference());
        requestRespondInbound.setDateReceived(inbound.getDateReceived());
        requestRespondInbound.setProductSku(inbound.getInventory().getSku());
        requestRespondInbound.setQuantity(inbound.getQuantity());
        requestRespondInbound.setLocation(inbound.getLocation());
        requestRespondInbound.setRemarks(inbound.getRemarks());
        requestRespondInbound.setStatusCode(200);
        requestRespondInbound.setMessage("Inbound with reference: " + requestInboundReference + " found successfully");

        return requestRespondInbound;
    }

    public RequestRespondInbound getInboundBySku(String requestInboundSku) {
        RequestRespondInbound requestRespondInbound = new RequestRespondInbound();
        List<Inbound> listOfInbounds = inboundRepo.findByInventorySku(requestInboundSku);
        if(listOfInbounds.isEmpty()) {
            throw new ResourceNotFoundException("getInboundBySku failed: Inbound not found by Sku: " + requestInboundSku);
        }
        requestRespondInbound.setListOfInbound(listOfInbounds);
        requestRespondInbound.setStatusCode(200);
        requestRespondInbound.setMessage("Inbound with productSku: " + requestInboundSku + " found successfully");

        return requestRespondInbound;
    }

    public RequestRespondInbound getAllInbound() {
        RequestRespondInbound requestRespondInbound = new RequestRespondInbound();
        List<Inbound> listOfInbounds = inboundRepo.findAll();
        if(listOfInbounds.isEmpty()) {
            throw new ResourceNotFoundException("getAllInbound failed: No inbounds record is found in the system");
        }
        requestRespondInbound.setListOfInbound(listOfInbounds);
        requestRespondInbound.setStatusCode(200);
        requestRespondInbound.setMessage("All inbound found successfully");

        return requestRespondInbound;
    }

    @Transactional
    @Caching(evict = {
            @CacheEvict(value = "inventoryList", key = "'all'"),
            @CacheEvict(value = "dailyReport", allEntries = true)
    })
    public RequestRespondInbound registerInbound(RequestRespondInbound inboundRegistrationRequest) {
        RequestRespondInbound requestRespondInbound = new RequestRespondInbound();
        Inventory inventory = inventoryRepo.findAndLockBySku(inboundRegistrationRequest.getProductSku())
                .orElseThrow(() -> new ResourceNotFoundException("registerInbound failed: Inbound not found by Sku: " + inboundRegistrationRequest.getProductSku()));
        if(inventory.getLocation().equalsIgnoreCase(inboundRegistrationRequest.getLocation())) {
            Inbound inbound = new Inbound();
            if(Objects.nonNull(inboundRegistrationRequest.getReference()) && !inboundRegistrationRequest.getReference().isEmpty()) {
                inbound.setReference(inboundRegistrationRequest.getReference());
            } else {
                String referenceTicket = "INBOUND-" + System.currentTimeMillis() + "-" + UUID.randomUUID().toString().toUpperCase().substring(0,8);
                inbound.setReference(referenceTicket);
            }
            if(Objects.nonNull(inboundRegistrationRequest.getDateReceived())) {
                inbound.setDateReceived(inboundRegistrationRequest.getDateReceived());
            } else {
                inbound.setDateReceived(new Date());
            }
            inbound.setInventory(inventory);
            inbound.setQuantity(inboundRegistrationRequest.getQuantity());
            inbound.setLocation(inboundRegistrationRequest.getLocation());
            inbound.setRemarks(inboundRegistrationRequest.getRemarks());
            Inbound inboundRegistered = inboundRepo.save(inbound);

            /*
                For existing database records that you looked up using a repository, simply use your .set() methods inside a @Transactional block.
                Hibernate handles the persistence lifecycle completely.
                What that mean for this case, I don't need to set the Inventory. It will be automatically updated when Inbound is updated.
                It's called Automatic Dirty Checking when using @Transactional
            */
            inventory.setQuantity(inventory.getQuantity() + inboundRegistered.getQuantity());
            requestRespondInbound.setStatusCode(200);
            requestRespondInbound.setListOfInbound(List.of(inbound));
            requestRespondInbound.setMessage("Inbound has been registered successfully");
        } else {
            throw new IllegalArgumentException(
                    "Location mismatched, SKU : '" + inventory.getSku()
                    + "' is assigned to '" + inventory.getLocation()
                    + "', you just set to '" + inboundRegistrationRequest.getLocation() + "'."
            );
        }

        return requestRespondInbound;
    }

    @Transactional
    @Caching(evict = {
            @CacheEvict(value = "inventoryList", key = "'all'"),
            @CacheEvict(value = "dailyReport", allEntries = true)
    })
    public RequestRespondInbound bulkRegisterInbound(MultipartFile file, int header) {
        List<Inbound> inboundList = new ArrayList<>();
        RequestRespondInbound requestRespondInbound = new RequestRespondInbound();
        SimpleDateFormat dateFormat = new SimpleDateFormat("yyyy-MM-dd");

        try (InputStream inputStream = file.getInputStream();
             Workbook workbook = new XSSFWorkbook(inputStream)) {

            Sheet sheet = workbook.getSheetAt(0);
            for (Row row : sheet) {
                if(row.getRowNum() <= header) {
                    continue;
                }

                // Matches EXCEL_TEMPLATES.INBOUND:
                // 0: No | 1: InboundID (ignored) | 2: Reference | 3: DateReceived | 4: SKU | 5: Quantity | 6: Location | 7: Remarks
                String reference = ExcelHelper.getCleanCellValue(row.getCell(2));
                String dateStr = ExcelHelper.getCleanCellValue(row.getCell(3));
                String sku = ExcelHelper.getCleanCellValue(row.getCell(4));
                String quantityStr = ExcelHelper.getCleanCellValue(row.getCell(5));
                String location = ExcelHelper.getCleanCellValue(row.getCell(6));
                String remarks = ExcelHelper.getCleanCellValue(row.getCell(7));

                if(sku.isEmpty() || quantityStr.isEmpty() || location.isEmpty()) {
                    continue;
                }

                int quantity = Integer.parseInt(quantityStr);
                if(quantity <= 0) {
                    continue;
                }
                Inventory inventory = inventoryRepo.findAndLockBySku(sku)
                        .orElseThrow(() -> new ResourceNotFoundException("bulkRegisterInbound failed: Inventory not found by Sku: " + sku));

                if(!inventory.getLocation().equalsIgnoreCase(location)) {
                    throw new IllegalArgumentException(
                            "Location mismatched, SKU : '" + inventory.getSku()
                                    + "' is assigned to '" + inventory.getLocation()
                                    + "', you just set to '" + location + "'."
                    );
                }

                Inbound inbound = new Inbound();
                if(!reference.isEmpty()) {
                    inbound.setReference(reference);
                } else {
                    String referenceTicket = "INBOUND-" + System.currentTimeMillis() + "-" + UUID.randomUUID().toString().toUpperCase().substring(0, 8);
                    inbound.setReference(referenceTicket);
                }

                if(!dateStr.isEmpty()) {
                    inbound.setDateReceived(dateFormat.parse(dateStr));
                } else {
                    inbound.setDateReceived(new Date());
                }

                inbound.setInventory(inventory);
                inbound.setQuantity(quantity);
                inbound.setLocation(location);
                inbound.setRemarks(remarks);
                inventory.setQuantity(inventory.getQuantity() + quantity);
                inboundList.add(inbound);
            }

            if(!inboundList.isEmpty()) {
                List<Inbound> savedInbounds = inboundRepo.saveAll(inboundList);
                requestRespondInbound.setListOfInbound(savedInbounds);
                requestRespondInbound.setStatusCode(200);
                requestRespondInbound.setMessage("Inbound batch has been registered successfully");
            }
        } catch (Exception e) {
            log.error("bulkRegisterInbound failed for file: " + file.getOriginalFilename() + ", : " + e);
            throw new DataIntegrityViolationException("bulkRegisterInbound failed: due to file parsing or data constraints: " + e.getMessage());
        }
        return requestRespondInbound;
    }


    @Transactional
    @Caching(evict = {
            @CacheEvict(value = "inventoryList", key = "'all'"),
            @CacheEvict(value = "dailyReport", allEntries = true)
    })
    public RequestRespondInbound updateInbound(Long inboundId, RequestRespondInbound requestUpdateInbound) {
        RequestRespondInbound requestRespondInbound = new RequestRespondInbound();
        if(requestUpdateInbound.getQuantity() < 0){
            throw new DataIntegrityViolationException("updateInbound failed: Quantity must be more than 0");
        }
        Inbound inbound = inboundRepo.findById(inboundId).
                orElseThrow(() -> new ResourceNotFoundException("updateInbound failed: Inbound not found by Id : " + inboundId));
        Inventory oldInventory = inventoryRepo.findAndLockById(inbound.getInventory().getId())
                .orElseThrow(() -> new ResourceNotFoundException("updateInbound failed: Original inventory not found"));
        if(oldInventory.getQuantity() < inbound.getQuantity()) {
            throw new DataIntegrityViolationException("updateInbound failed: Cannot reduce inbound quantity below already shipped stock");
        }
        oldInventory.setQuantity(oldInventory.getQuantity() - inbound.getQuantity());
        Inventory targetInventory = oldInventory;
        //This logic is for locking the 2nd product SKU if the 2nd SKU is different than the 1st SKU
        if(Objects.nonNull(requestUpdateInbound.getProductSku())
        && !requestUpdateInbound.getProductSku().isEmpty()
        && !requestUpdateInbound.getProductSku().equals(oldInventory.getSku())) {
            targetInventory = inventoryRepo.findAndLockBySku(requestUpdateInbound.getProductSku())
                    .orElseThrow(() -> new ResourceNotFoundException("updateInbound failed: Inventory not found by SKU: " + requestUpdateInbound.getProductSku()));
        }
        inbound = getInboundFields(requestUpdateInbound, inbound, targetInventory);
        targetInventory.setQuantity(targetInventory.getQuantity() + requestUpdateInbound.getQuantity());
        inboundRepo.save(inbound);
        requestRespondInbound.setStatusCode(200);
        requestRespondInbound.setMessage("Inbound updated successfully");

        return requestRespondInbound;
    }

    @Transactional
    @Caching(evict = {
            @CacheEvict(value = "inventoryList", key = "'all'"),
            @CacheEvict(value = "dailyReport", allEntries = true)
    })
    public RequestRespondInbound deleteInbound(Long requestInboundById) {
        RequestRespondInbound requestRespondInbound = new RequestRespondInbound();
        Inbound inbound = inboundRepo.findById(requestInboundById)
                .orElseThrow(() -> new ResourceNotFoundException("deleteInbound failed: Inbound not be found by Id: " + requestInboundById));
        Inventory inventory = inventoryRepo.findAndLockById(inbound.getInventory().getId())
                .orElseThrow(() -> new ResourceNotFoundException("deleteInbound failed: Inventory not found by Inventory Id: " + inbound.getInventory().getId()));
        int inboundQuantity = inbound.getQuantity();
        if(inventory.getQuantity() < inboundQuantity) {
            throw new DataIntegrityViolationException("deleteInbound failed: Cannot delete inbound because inbound quantity exceed the inventory quantity");
        }
        inboundRepo.deleteById(requestInboundById);
        inventory.setQuantity(inventory.getQuantity() - inboundQuantity);
        requestRespondInbound.setStatusCode(200);
        requestRespondInbound.setMessage("Inbound successfully deleted");

        return requestRespondInbound;
    }

    private Inbound getInboundFields(RequestRespondInbound requestUpdateInbound, Inbound inbound, Inventory inventory) {
        if(Objects.nonNull(requestUpdateInbound.getReference()) && !requestUpdateInbound.getReference().isEmpty()) {
            inbound.setReference(requestUpdateInbound.getReference());
        }
        if(Objects.nonNull(requestUpdateInbound.getDateReceived())) {
            inbound.setDateReceived(requestUpdateInbound.getDateReceived());
        }
        if(Objects.nonNull(inventory.getSku())) {
            inbound.setInventory(inventory);
        }
        if(Objects.nonNull(requestUpdateInbound.getQuantity())) {
            inbound.setQuantity(requestUpdateInbound.getQuantity());
        }
        if(Objects.nonNull(requestUpdateInbound.getLocation()) && !requestUpdateInbound.getLocation().isEmpty()) {
            inbound.setLocation(requestUpdateInbound.getLocation());
        }
        if(Objects.nonNull(requestUpdateInbound.getRemarks()) && !requestUpdateInbound.getRemarks().isEmpty()) {
            inbound.setRemarks(requestUpdateInbound.getRemarks());
        }
        return inbound;
    }
}

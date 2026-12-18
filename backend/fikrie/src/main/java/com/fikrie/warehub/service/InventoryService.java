package com.fikrie.warehub.service;

import com.fikrie.warehub.datatransferobject.InventoryDTO;
import com.fikrie.warehub.datatransferobject.RequestRespondInventory;
import com.fikrie.warehub.exception.ResourceNotFoundException;
import com.fikrie.warehub.model.warehouse.Inventory;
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
import org.springframework.cache.annotation.Cacheable;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

@Service
@Slf4j
@RequiredArgsConstructor
public class InventoryService {

    private final InventoryRepo inventoryRepo;

    public RequestRespondInventory getInventory(String requestInventoryName) {
        RequestRespondInventory requestRespondInventory = new RequestRespondInventory();
        Inventory inventory = inventoryRepo.findByName(requestInventoryName)
                .orElseThrow(() -> new ResourceNotFoundException("getInventory failed: Inventory not found with name: " + requestInventoryName));
        requestRespondInventory.setInventory(inventory);
        requestRespondInventory.setStatusCode(200);
        requestRespondInventory.setMessage("Inventory with name : " + requestInventoryName + " found successfully");

        return requestRespondInventory;
    }

    @CacheEvict(value = "inventoryList", key = "'all'")
    public RequestRespondInventory singleRegister(RequestRespondInventory inventoryRegistrationRequest) {
        RequestRespondInventory requestRespondInventory = new RequestRespondInventory();
        if( inventoryRegistrationRequest.getQuantity() < 0) {
            throw new DataIntegrityViolationException("singleRegister failed: quantity cannot be less than 0");
        }
        Inventory inventory = new Inventory();
        inventory.setCategory(inventoryRegistrationRequest.getCategory());
        inventory.setSku(inventoryRegistrationRequest.getSku());
        inventory.setName(inventoryRegistrationRequest.getName());
        inventory.setLocation(inventoryRegistrationRequest.getLocation());
        inventory.setQuantity(inventoryRegistrationRequest.getQuantity());
        inventory.setSupplier(inventoryRegistrationRequest.getSupplier());
        Inventory inventoryRegistered = inventoryRepo.save(inventory);
        requestRespondInventory.setInventory(inventoryRegistered);
        requestRespondInventory.setStatusCode(200);
        requestRespondInventory.setMessage("Inventory has been registered successfully");

        return requestRespondInventory;
    }

    @Transactional
    @CacheEvict(value = "inventoryList", key = "'all'")
    public RequestRespondInventory bulkRegister(MultipartFile file, int header) {
        List<Inventory> inventoryList = new ArrayList<>();
        RequestRespondInventory requestRespondInventory = new RequestRespondInventory();
        try (InputStream inputStream = file.getInputStream();
             Workbook workbook = new XSSFWorkbook(inputStream)) {
            //getSheetAt(i) means reading the file from the (i) tab. not the (i) column/row.
            Sheet sheet = workbook.getSheetAt(0);
            for(Row row : sheet) {
                //There are possibilities the excel is not standardized. The starting row might be
                // different for every file. To skip any title/empty lines inside the excel sheet
                if(row.getRowNum() <= header) {
                    continue;
                }
                String sku = ExcelHelper.getCleanCellValue(row.getCell(1));
                String itemName = ExcelHelper.getCleanCellValue(row.getCell(3));
                if(sku.isEmpty() || itemName.isEmpty()) {
                    continue;
                }
                //Since we have standardized the column index(0 = No, 1 = SKU Code, 2 = Category, ...),
                //The assignment value from row.getCell(i) to the Inventory should follow that.
                Inventory inventory = new Inventory();
                inventory.setSku(ExcelHelper.getCleanCellValue(row.getCell(1)));
                inventory.setCategory(ExcelHelper.getCleanCellValue(row.getCell(2)));
                inventory.setName(ExcelHelper.getCleanCellValue(row.getCell(3)));
                inventory.setLocation(ExcelHelper.getCleanCellValue(row.getCell(4)));
                inventory.setQuantity(Integer.parseInt(ExcelHelper.getCleanCellValue(row.getCell(5))));
                inventory.setSupplier(ExcelHelper.getCleanCellValue(row.getCell(6)));
                inventoryList.add(inventory);
            }
            if(!inventoryList.isEmpty()) {
                inventoryRepo.saveAll(inventoryList);
                requestRespondInventory.setStatusCode(200);
                requestRespondInventory.setMessage("Inventory batch has been registered successfully");
            }
        } catch (Exception e) {
            log.error("BulkRegister failed for file: " + file.getOriginalFilename() + ", : " + e);
            throw new DataIntegrityViolationException("Inventory bulkRegister failed: due to file parsing or data constraints: " + e.getMessage());
        }
        return requestRespondInventory;
    }

    @Transactional
    @CacheEvict(value = "inventoryList", key = "'all'")
    public RequestRespondInventory updateInventory(String sku, Inventory requestUpdateInventory) {
        RequestRespondInventory requestRespondInventory = new RequestRespondInventory();
        Inventory inventoryInDb = inventoryRepo.findAndLockBySku(sku)
                .orElseThrow(() -> new ResourceNotFoundException("updateInventory failed: Inventory not found by SKU: " + sku));
        Inventory updatedinventory = getInventoryFields(requestUpdateInventory, inventoryInDb);
        Inventory savedInventory = inventoryRepo.save(updatedinventory);
        requestRespondInventory.setInventory(savedInventory);
        requestRespondInventory.setStatusCode(200);
        requestRespondInventory.setMessage("Inventory updated successfully");

        return requestRespondInventory;
    }

    @Transactional
    @CacheEvict(value = "inventoryList", key = "'all'")
    public RequestRespondInventory deleteInventory(Integer requestInventoryById) {
        RequestRespondInventory requestRespondInventory = new RequestRespondInventory();
        Inventory inventory = inventoryRepo.findAndLockById(requestInventoryById)
                .orElseThrow(() -> new ResourceNotFoundException("deleteInventory failed: Inventory not found by Id: " + requestInventoryById));
        inventoryRepo.delete(inventory);
        requestRespondInventory.setStatusCode(200);
        requestRespondInventory.setMessage("Inventory successfully deleted");

        return requestRespondInventory;
    }

    @Cacheable(value = "inventoryList", key = "'all'")
    public RequestRespondInventory getAllInventory() {
        RequestRespondInventory requestRespondInventory = new RequestRespondInventory();
        List<InventoryDTO> listOfInventoryDTO = inventoryRepo.findAllBy();
        if(listOfInventoryDTO.isEmpty()) {
           throw new ResourceNotFoundException("getAllInventory failed: No inventory records is found in the system.");
        }
        requestRespondInventory.setListOfInventoryDTO(listOfInventoryDTO);
        requestRespondInventory.setStatusCode(200);
        requestRespondInventory.setMessage("Inventory updated successfully");

        return requestRespondInventory;
    }

    private Inventory getInventoryFields(Inventory requestUpdateInventory, Inventory inventory) {
        if(Objects.nonNull(requestUpdateInventory.getCategory()) && !requestUpdateInventory.getCategory().isEmpty()) {
            inventory.setCategory(requestUpdateInventory.getCategory());
        }
        if(Objects.nonNull(requestUpdateInventory.getSku()) && !requestUpdateInventory.getSku().isEmpty()) {
            inventory.setSku(requestUpdateInventory.getSku());
        }
        if(Objects.nonNull(requestUpdateInventory.getName()) && !requestUpdateInventory.getName().isEmpty()) {
            inventory.setName(requestUpdateInventory.getName());
        }
        if(Objects.nonNull(requestUpdateInventory.getLocation()) && !requestUpdateInventory.getLocation().isEmpty()) {
            inventory.setLocation(requestUpdateInventory.getLocation());
        }
        if(Objects.nonNull(requestUpdateInventory.getQuantity())) {
            if(requestUpdateInventory.getQuantity() < 0){
                throw new DataIntegrityViolationException("getInventory failed: Inventory quantity cannot be less than 0");
            }
            inventory.setQuantity(requestUpdateInventory.getQuantity());
        }
        if(Objects.nonNull(requestUpdateInventory.getSupplier()) && !requestUpdateInventory.getSupplier().isEmpty()) {
            inventory.setSupplier(requestUpdateInventory.getSupplier());
        }
        return inventory;
    }
}

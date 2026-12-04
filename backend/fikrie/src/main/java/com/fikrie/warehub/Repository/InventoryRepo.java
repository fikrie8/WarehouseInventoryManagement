package com.fikrie.warehub.Repository;

import com.fikrie.warehub.DataTransferObject.InventoryDTO;
import com.fikrie.warehub.Model.Inventory;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface InventoryRepo extends JpaRepository<Inventory, Integer> {

    Optional<Inventory> findByName(String name);
    Optional<Inventory> findBySku(String sku);
    List<InventoryDTO> findAllBy();
}

package com.fikrie.warehub.repository.warehouse;

import com.fikrie.warehub.datatransferobject.InventoryDTO;
import com.fikrie.warehub.model.warehouse.Inventory;
import jakarta.persistence.LockModeType;
import jakarta.persistence.QueryHint;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.QueryHints;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface InventoryRepo extends JpaRepository<Inventory, Integer> {

    Optional<Inventory> findByName(String name);
    Optional<Inventory> findBySku(String sku);
    List<InventoryDTO> findAllBy();

    /**
     * Fetches an Inventory record and acquires a database-level PESSIMISTIC_WRITE lock.
     * Must be called inside an active @Transactional method; blocks other transactions
     * modifying this row until the current transaction commits (3s timeout).
     */

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @QueryHints({@QueryHint(name="jakarta.persistence.lock.timeout", value="3000")})
    @Query("SELECT i FROM Inventory i WHERE i.sku = :sku")
    Optional<Inventory> findAndLockBySku(@Param("sku")String sku);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @QueryHints({@QueryHint(name="jakarta.persistence.lock.timeout", value="3000")})
    @Query("SELECT i FROM Inventory i WHERE i.id = :id")
    Optional<Inventory> findAndLockById(@Param("id")Integer id);
}

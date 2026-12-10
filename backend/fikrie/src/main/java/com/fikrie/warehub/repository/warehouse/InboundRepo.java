package com.fikrie.warehub.repository.warehouse;

import com.fikrie.warehub.datatransferobject.DailyActivityProjection;
import com.fikrie.warehub.datatransferobject.TopMoverProjection;
import com.fikrie.warehub.model.warehouse.Inbound;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Date;
import java.util.List;
import java.util.Optional;

@Repository
public interface InboundRepo extends JpaRepository<Inbound, Long> {

    Optional<Inbound> findByReference(String name);
    List<Inbound> findByInventorySku(String sku);
    @Query("SELECT i FROM Inbound i JOIN FETCH i.inventory")
    List<Inbound> findAllWithInventory();
    @Query("""
                SELECT inv.id AS inventoryId,
                       inv.sku AS sku,
                       inv.name AS name,
                       inv.category AS category,
                       COUNT(i.id) AS transactionCount,
                       COALESCE(SUM(i.quantity), 0L) AS totalQuantity
                FROM Inbound i
                JOIN i.inventory inv
                WHERE FUNCTION('DATE', i.dateReceived) = FUNCTION('DATE', :targetDate)
                GROUP BY inv.id, inv.sku, inv.name, inv.category
            """)
    List<DailyActivityProjection> findDailyInboundByItem(@Param("targetDate") Date targetDate);

    @Query("""
                SELECT inv.id AS inventoryId,
                       inv.sku AS sku,
                       inv.name AS name,
                       inv.category AS category,
                       COALESCE(SUM(i.quantity), 0L) AS totalQuantity,
                       COUNT(i.id) AS transactionCount
                FROM Inbound i
                JOIN i.inventory inv
                WHERE (:startDate IS NULL OR FUNCTION('DATE', i.dateReceived) >= FUNCTION('DATE', :startDate))
                  AND (:endDate IS NULL OR FUNCTION('DATE', i.dateReceived) <= FUNCTION('DATE', :endDate))
                GROUP BY inv.id, inv.sku, inv.name, inv.category
                ORDER BY COUNT(i.id) DESC, SUM(i.quantity) DESC
            """)
    List<TopMoverProjection> findTopInboundMovers(
            @Param("startDate") Date startDate,
            @Param("endDate") Date endDate,
            Pageable pageable
    );
}

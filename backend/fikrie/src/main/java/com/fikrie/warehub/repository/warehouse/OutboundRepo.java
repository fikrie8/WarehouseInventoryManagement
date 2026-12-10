package com.fikrie.warehub.repository.warehouse;

import com.fikrie.warehub.datatransferobject.DailyActivityProjection;
import com.fikrie.warehub.datatransferobject.TopMoverProjection;
import com.fikrie.warehub.model.warehouse.Outbound;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Date;
import java.util.List;
import java.util.Optional;

@Repository
public interface OutboundRepo extends JpaRepository<Outbound, Long> {

    Optional<Outbound> findByReference(String name);
    List<Outbound> findByInventorySku(String sku);
    @Query("SELECT o FROM Outbound o JOIN FETCH o.inventory")
    List<Outbound> findAllWithInventory();
    @Query("""
                SELECT inv.id AS inventoryId,
                       inv.sku AS sku,
                       inv.name AS name,
                       inv.category AS category,
                       COUNT(o.id) AS transactionCount,
                       COALESCE(SUM(o.quantity), 0L) AS totalQuantity
                FROM Outbound o
                JOIN o.inventory inv
                WHERE FUNCTION('DATE', o.dateShipped) = FUNCTION('DATE', :targetDate)
                GROUP BY inv.id, inv.sku, inv.name, inv.category
            """)
    List<DailyActivityProjection> findDailyOutboundByItem(@Param("targetDate") Date targetDate);


    @Query("""
        SELECT inv.id AS inventoryId,
               inv.sku AS sku,
               inv.name AS name,
               inv.category AS category,
               COALESCE(SUM(o.quantity), 0L) AS totalQuantity,
               COUNT(o.id) AS transactionCount
        FROM Outbound o
        JOIN o.inventory inv
        WHERE (:startDate IS NULL OR FUNCTION('DATE', o.dateShipped) >= FUNCTION('DATE', :startDate))
          AND (:endDate IS NULL OR FUNCTION('DATE', o.dateShipped) <= FUNCTION('DATE', :endDate))
        GROUP BY inv.id, inv.sku, inv.name, inv.category
        ORDER BY COUNT(o.id) DESC, SUM(o.quantity) DESC
    """)
    List<TopMoverProjection> findTopOutboundMovers(
            @Param("startDate") Date startDate,
            @Param("endDate") Date endDate,
            Pageable pageable
    );
}

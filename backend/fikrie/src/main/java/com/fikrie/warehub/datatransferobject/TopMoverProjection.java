package com.fikrie.warehub.datatransferobject;

import tools.jackson.databind.annotation.JsonDeserialize;

/**
 * Read-only JPA projection interface used by InboundRepo and OutboundRepo to map
 * aggregated SQL query results directly into Java objects.

 * WHY AN INTERFACE IS USED INSTEAD OF A DTO CLASS IN JPQL:
 * - If we used a regular DTO class in JPQL, we would have to write:
 *   "SELECT new com.fikrie.warehub.DataTransferObject.TopMoverDTO(...)" with the full package path.
 * - With an interface projection, we simply use "AS" column aliases in our JPQL query
 *   (e.g., "SELECT inv.sku AS sku, COUNT(i.id) AS transactionCount").
 * - At runtime, Spring Data JPA automatically creates a hidden proxy object behind the scenes
 *   and matches each "AS" column alias to the matching getter method name (e.g., AS sku -> getSku()).

 * WHY @JsonDeserialize IS NEEDED:
 * - Java interfaces cannot be instantiated directly with "new".
 * - When TestRestTemplate receives JSON during integration tests and converts it back into
 *   RequestRespondAnalysis, Jackson needs a concrete class to instantiate.
 * - assigning {@JsonDeserialize(as = TopMoverDTO.class)} tells Jackson to create a {TopMoverDTO}
 *   object whenever it reads JSON into this interface.
 **/
@JsonDeserialize(as = TopMoverDTO.class)
public interface TopMoverProjection {
    Long getInventoryId();
    String getSku();
    String getName();
    String getCategory();
    Long getTotalQuantity();
    Long getTransactionCount();
}

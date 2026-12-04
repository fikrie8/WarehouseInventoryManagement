package com.fikrie.warehub.DataTransferObject;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Concrete implementation class for {TopMoverProjection}.

 * HOW THIS WORKS WITH THE INTERFACE:
 * 1. During normal API requests (DB -> Backend -> React):
 *    Spring Data JPA reads the JPQL query aliases ("AS sku", "AS totalQuantity") into a
 *    read-only {TopMoverProjection} proxy, which Jackson converts to JSON for React.
 * 2. During Integration Tests (JSON -> TestRestTemplate):
 *    Since Java cannot run {new TopMoverProjection()} on an interface, Jackson uses
 *    {@JsonDeserialize(as = TopMoverDTO.class)} to instantiate this concrete class
 *    and populate its fields from the incoming JSON response.
 **/
@Data
@NoArgsConstructor
@AllArgsConstructor
public class TopMoverDTO implements TopMoverProjection {
    private Long inventoryId;
    private String sku;
    private String name;
    private String category;
    private Long totalQuantity;
    private Long transactionCount;
}

package com.fikrie.warehub.datatransferobject;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.Date;

@Data
@NoArgsConstructor
@AllArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
@JsonIgnoreProperties(ignoreUnknown = true)
public class CombinationOfInboundOutboundActivityDTO {
    private Date date;
    private Long inventoryId;
    private String sku;
    private String name;
    private String category;
    private long inboundTransactions;
    private long inboundQuantity;
    private long outboundTransactions;
    private long outboundQuantity;
}

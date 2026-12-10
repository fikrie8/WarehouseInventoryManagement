package com.fikrie.warehub.datatransferobject;

import com.fikrie.warehub.model.warehouse.Inbound;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.Data;

import java.util.Date;
import java.util.List;

@Data
@JsonInclude(JsonInclude.Include.NON_NULL)
@JsonIgnoreProperties(ignoreUnknown = true)
public class RequestRespondInbound {

    private int statusCode;
    private String reference;
    private Date dateReceived;
    private String productSku;
    private int quantity;
    private String location;
    private String remarks;
    private String message;
    private String error;
    private List<Inbound> listOfInbound;
}

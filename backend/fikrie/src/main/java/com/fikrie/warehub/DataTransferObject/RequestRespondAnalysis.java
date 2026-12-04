package com.fikrie.warehub.DataTransferObject;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.Data;

import java.util.List;

@Data
@JsonInclude(JsonInclude.Include.NON_NULL)
@JsonIgnoreProperties(ignoreUnknown = true)
public class RequestRespondAnalysis {
    private int statusCode;
    private String message;
    private String error;

    // Populated for Sub-Tab 1: Daily Report
    private List<CombinationOfInboundOutboundActivityDTO> dailyReport;

    // Populated for Sub-Tab 2: Inbound Report (Top 5 / 10 / 50)
    private List<TopMoverProjection> topInboundReport;

    // Populated for Sub-Tab 3: Outbound Report (Top 5 / 10 / 50)
    private List<TopMoverProjection> topOutboundReport;
}

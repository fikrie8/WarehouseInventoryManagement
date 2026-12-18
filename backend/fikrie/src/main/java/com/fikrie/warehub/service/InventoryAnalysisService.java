package com.fikrie.warehub.service;

import com.fikrie.warehub.datatransferobject.DailyActivityProjection;
import com.fikrie.warehub.datatransferobject.CombinationOfInboundOutboundActivityDTO;
import com.fikrie.warehub.datatransferobject.RequestRespondAnalysis;
import com.fikrie.warehub.datatransferobject.TopMoverProjection;
import com.fikrie.warehub.repository.warehouse.InboundRepo;
import com.fikrie.warehub.repository.warehouse.OutboundRepo;
import lombok.RequiredArgsConstructor;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;

@Service
@RequiredArgsConstructor
public class InventoryAnalysisService {

    private final InboundRepo inboundRepository;
    private final OutboundRepo outboundRepository;
    private static final Set<Integer> ALLOWED_LIMITS = Set.of(5, 10, 50);

    @Transactional(readOnly = true)
    @Cacheable(
            value = "dailyReport",
            key = "#date == null ? T(java.time.LocalDate).now().toString() : new java.text.SimpleDateFormat('yyyy-MM-dd').format(#date)"
    )
    public RequestRespondAnalysis getDailyReport(Date date) {
        Date targetDate = date;
        if(date == null) {
            targetDate = new Date();
        }
        List<DailyActivityProjection> inboundList = inboundRepository.findDailyInboundByItem(targetDate);
        List<DailyActivityProjection> outboundList = outboundRepository.findDailyOutboundByItem(targetDate);
        Map<Long, CombinationOfInboundOutboundActivityDTO> listOfInboundOutboundMerged = new LinkedHashMap<>();
        for (DailyActivityProjection row : inboundList) {
            CombinationOfInboundOutboundActivityDTO dto = new CombinationOfInboundOutboundActivityDTO();
            dto.setDate(targetDate);
            dto.setInventoryId(row.getInventoryId());
            dto.setSku(row.getSku());
            dto.setName(row.getName());
            dto.setCategory(row.getCategory());
            dto.setInboundTransactions(row.getTransactionCount());
            dto.setInboundQuantity(row.getTotalQuantity());
            dto.setOutboundTransactions(0L);
            dto.setOutboundQuantity(0L);
            listOfInboundOutboundMerged.put(row.getInventoryId(), dto);
        }
        for (DailyActivityProjection row : outboundList) {
            //Need to check from the merged list if there is any inventory from outbound that has the same id from inbound,
            // if there is any inventory id that exist, then we just update the outbound transaction & quantity
            CombinationOfInboundOutboundActivityDTO existingDto = listOfInboundOutboundMerged.get(row.getInventoryId());
            if(existingDto != null) {
                existingDto.setOutboundTransactions(row.getTransactionCount());
                existingDto.setOutboundQuantity(row.getTotalQuantity());
            } else {
                CombinationOfInboundOutboundActivityDTO dto = new CombinationOfInboundOutboundActivityDTO();
                dto.setDate(targetDate);
                dto.setInventoryId(row.getInventoryId());
                dto.setSku(row.getSku());
                dto.setName(row.getName());
                dto.setCategory(row.getCategory());
                dto.setOutboundTransactions(row.getTransactionCount());
                dto.setOutboundQuantity(row.getTotalQuantity());
                dto.setInboundTransactions(0L);
                dto.setInboundQuantity(0L);
                listOfInboundOutboundMerged.put(row.getInventoryId(), dto);
            }
        }

        RequestRespondAnalysis response = new RequestRespondAnalysis();
        response.setStatusCode(HttpStatus.OK.value());
        response.setMessage("Daily inventory activity retrieved for " + targetDate);
        response.setDailyReport(new ArrayList<>(listOfInboundOutboundMerged.values()));
        return response;
    }

    @Transactional(readOnly = true)
    public RequestRespondAnalysis getTopInboundReport(Date startDate, Date endDate, int limit) {
        validateDateRange(startDate, endDate);
        int safeLimitForInbound = 5;
        if (ALLOWED_LIMITS.contains(limit)) {
            safeLimitForInbound = limit;
        }
        List<TopMoverProjection> topInbound = inboundRepository.findTopInboundMovers(
                startDate, endDate, PageRequest.of(0, safeLimitForInbound)
        );

        RequestRespondAnalysis response = new RequestRespondAnalysis();
        response.setStatusCode(HttpStatus.OK.value());
        response.setMessage("Top " + safeLimitForInbound + " inbound items retrieved successfully");
        response.setTopInboundReport(topInbound);
        return response;
    }

    @Transactional(readOnly = true)
    public RequestRespondAnalysis getTopOutboundReport(Date startDate, Date endDate, int limit) {
        validateDateRange(startDate, endDate);
        int safeLimitForOutbound = 5;
        if (ALLOWED_LIMITS.contains(limit)) {
            safeLimitForOutbound = limit;
        }
        List<TopMoverProjection> topOutbound = outboundRepository.findTopOutboundMovers(
                startDate, endDate, PageRequest.of(0, safeLimitForOutbound)
        );

        RequestRespondAnalysis response = new RequestRespondAnalysis();
        response.setStatusCode(HttpStatus.OK.value());
        response.setMessage("Top " + safeLimitForOutbound + " outbound items retrieved successfully");
        response.setTopOutboundReport(topOutbound);
        return response;
    }

    private void validateDateRange(Date startDate, Date endDate) {
        if (startDate == null || endDate == null) {
            throw new IllegalArgumentException("Both startDate and endDate are required");
        }
        if (startDate.after(endDate)) {
            throw new IllegalArgumentException("startDate cannot be after endDate");
        }
    }
}

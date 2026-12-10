package com.fikrie.warehub.controller;

import com.fikrie.warehub.datatransferobject.RequestRespondAnalysis;
import com.fikrie.warehub.service.InventoryAnalysisService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.*;

import java.util.Date;

@RestController
@RequestMapping("/inventory/analysis")
@PreAuthorize("hasAnyAuthority('MANAGER', 'ADMIN')")
@RequiredArgsConstructor
public class InventoryAnalysisController {

    private final InventoryAnalysisService analysisService;

    // GET /inventory/analysis/daily?date=2026-11-20 -> fetches specific date
    @GetMapping("/daily-report")
    public ResponseEntity<RequestRespondAnalysis> getDailyReport(
            @RequestParam(required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) Date date
    ) {
        return ResponseEntity.ok(analysisService.getDailyReport(date));
    }

    // GET /inventory/analysis/inbound?limit=10&startDate=2026-11-01&endDate=2026-11-23
    @GetMapping("/top-inbound")
    public ResponseEntity<RequestRespondAnalysis> getTopInboundReport(
            @RequestParam(defaultValue = "5") int limit,
            @RequestParam(required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) Date startDate,
            @RequestParam(required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) Date endDate
    ) {
        return ResponseEntity.ok(analysisService.getTopInboundReport(startDate, endDate, limit));
    }

    // GET /inventory/analysis/outbound?limit=10&startDate=2026-11-01&endDate=2026-11-23
    @GetMapping("/top-outbound")
    public ResponseEntity<RequestRespondAnalysis> getTopOutboundReport(
            @RequestParam(defaultValue = "5") int limit,
            @RequestParam(required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) Date startDate,
            @RequestParam(required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) Date endDate
    ) {
        return ResponseEntity.ok(analysisService.getTopOutboundReport(startDate, endDate, limit));
    }
}
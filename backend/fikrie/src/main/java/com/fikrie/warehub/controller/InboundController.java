package com.fikrie.warehub.controller;

import com.fikrie.warehub.datatransferobject.RequestRespondInbound;
import com.fikrie.warehub.service.InboundService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/inbound")
@RequiredArgsConstructor
public class InboundController {

    private final InboundService inboundService;

    @GetMapping("/get-by-reference")
    public ResponseEntity<RequestRespondInbound> getInboundByReference(@RequestBody RequestRespondInbound requestRespondInbound) {
        return ResponseEntity.ok(inboundService.getInboundByReference(requestRespondInbound.getReference()));
    }

    @GetMapping("/get-by-sku")
    public ResponseEntity<RequestRespondInbound> getInboundBySku(@RequestBody RequestRespondInbound requestRespondInbound) {
        return ResponseEntity.ok(inboundService.getInboundBySku(requestRespondInbound.getProductSku()));
    }

    @GetMapping("/get-all")
    public ResponseEntity<RequestRespondInbound> getAllInbound() {
        return ResponseEntity.ok(inboundService.getAllInbound());
    }

    @PostMapping("/register-inbound/single-upload")
    public ResponseEntity<RequestRespondInbound> registerInbound(@RequestBody RequestRespondInbound requestRespondInbound) {
        return ResponseEntity.ok(inboundService.registerInbound(requestRespondInbound));
    }

    @PostMapping("/register-inbound/bulk-upload")
    public ResponseEntity<RequestRespondInbound> registerBulkInbound(@RequestParam("file") MultipartFile file, @RequestParam("headerIndex") int headerIndex) {
        return ResponseEntity.ok(inboundService.bulkRegisterInbound(file, headerIndex));
    }

    @PutMapping("/update/{requestInboundId}")
    public ResponseEntity<RequestRespondInbound> updateInbound(@PathVariable(required = true) Long requestInboundId, @RequestBody RequestRespondInbound requestUpdateInbound) {
        return ResponseEntity.ok(inboundService.updateInbound(requestInboundId, requestUpdateInbound));
    }

    @DeleteMapping("/delete/{requestInboundId}")
    public ResponseEntity<RequestRespondInbound> deleteInbound(@PathVariable(required = true) Integer requestInboundId) {
        return ResponseEntity.ok(inboundService.deleteInbound(Long.valueOf(requestInboundId)));
    }
}

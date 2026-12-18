package com.fikrie.warehub.controller;

import com.fikrie.warehub.datatransferobject.RequestRespondOutbound;
import com.fikrie.warehub.service.OutboundService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/outbound")
@RequiredArgsConstructor
public class OutboundController {

    private final OutboundService outboundService;

    @GetMapping("/get-by-reference")
    public ResponseEntity<RequestRespondOutbound> getOutboundByReference(@RequestBody RequestRespondOutbound requestRespondOutbound) {
        return ResponseEntity.ok(outboundService.getOutboundByReference(requestRespondOutbound.getReference()));
    }

    @GetMapping("/get-by-sku")
    public ResponseEntity<RequestRespondOutbound> getOutboundBySku(@RequestBody RequestRespondOutbound requestRespondOutbound) {
        return ResponseEntity.ok(outboundService.getOutboundBySku(requestRespondOutbound.getProductSku()));
    }

    @GetMapping("/get-all")
    public ResponseEntity<RequestRespondOutbound> getAllOutbound() {
        return ResponseEntity.ok(outboundService.getAllOutbound());
    }

    @PostMapping("/register-outbound/single-upload")
    public ResponseEntity<RequestRespondOutbound> registerOutbound(@RequestBody RequestRespondOutbound requestRespondOutbound) {
        return ResponseEntity.ok(outboundService.registerOutbound(requestRespondOutbound));
    }

    @PostMapping("/register-outbound/bulk-upload")
    public ResponseEntity<RequestRespondOutbound> registerBulkOutbound(@RequestParam("file") MultipartFile file, @RequestParam("headerIndex") int headerIndex) {
        return ResponseEntity.ok(outboundService.bulkRegisterOutbound(file, headerIndex));
    }

    @PutMapping("/update/{requestOutboundId}")
    public ResponseEntity<RequestRespondOutbound> updateOutbound(@PathVariable(required = true) Long requestOutboundId, @RequestBody RequestRespondOutbound requestUpdateOutbound) {
        return ResponseEntity.ok(outboundService.updateOutbound(requestOutboundId, requestUpdateOutbound));
    }

    @DeleteMapping("/delete/{requestOutboundId}")
    public ResponseEntity<RequestRespondOutbound> deleteOutbound(@PathVariable(required = true) Integer requestOutboundId) {
        return ResponseEntity.ok(outboundService.deleteOutbound(Long.valueOf(requestOutboundId)));
    }
}

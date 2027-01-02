package com.fikrie.warehub.controller;

import com.fikrie.warehub.model.auth.LeaveRequest;
import com.fikrie.warehub.service.LeaveService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/leave")
@RequiredArgsConstructor
public class LeaveController {

    private final LeaveService leaveService;

    // 1. User applies for leave -> POST /api/leave/apply
    @PostMapping("/apply")
    @PreAuthorize("#request.username == authentication.principal.username or hasAnyAuthority('MANAGER', 'ADMIN')")
    public ResponseEntity<LeaveRequest> applyLeave(@RequestBody LeaveRequest request) {
        return ResponseEntity.ok(leaveService.applyLeave(request));
    }

    // 2. Manager/Admin fetches all leave requests -> GET /api/leave/all
    @GetMapping("/all")
    @PreAuthorize("hasAnyAuthority('MANAGER', 'ADMIN', 'HUMAN_RESOURCE')")
    public ResponseEntity<List<LeaveRequest>> getAllLeaves() {
        return ResponseEntity.ok(leaveService.getAllLeaves());
    }

    // 3. Regular user fetches their own leave history -> GET /api/leave/my-leaves/{username}
    @GetMapping("/my-leaves/{username}")
    @PreAuthorize("#username == authentication.principal.username or hasAnyAuthority('MANAGER', 'ADMIN', 'HUMAN_RESOURCE')")
    public ResponseEntity<List<LeaveRequest>> getMyLeaves(@PathVariable String username) {
        return ResponseEntity.ok(leaveService.getUserLeaves(username));
    }

    // 4. Manager/Admin approves or rejects -> PUT /api/leave/{leaveId}/status
    @PutMapping("/{leaveId}/status")
    @PreAuthorize("hasAnyAuthority('MANAGER', 'ADMIN', 'HUMAN_RESOURCE')")
    public ResponseEntity<LeaveRequest> updateLeaveStatus(
            @PathVariable Long leaveId,
            @RequestBody Map<String, String> payload,
            Authentication authentication) {
        String status = payload.get("status");
        String reviewerUsername = authentication.getName();
        return ResponseEntity.ok(leaveService.updateLeaveStatus(leaveId, status, reviewerUsername));
    }
}
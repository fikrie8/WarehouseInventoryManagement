package com.fikrie.warehub.controller;

import com.fikrie.warehub.model.auth.Notifications;
import com.fikrie.warehub.service.NotificationService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/notifications")
@RequiredArgsConstructor
public class NotificationController {

    private final NotificationService notificationService;

    // 1. Fetch notifications on page load -> GET /api/notifications/{username}
    @GetMapping("/{username}")
    @PreAuthorize("#username == authentication.principal.username or hasAnyAuthority('MANAGER', 'ADMIN')")
    public ResponseEntity<List<Notifications>> getUserNotifications(@PathVariable String username) {
        return ResponseEntity.ok(notificationService.getUserNotifications(username));
    }

    // 2. Mark notification as read when clicked -> PUT /api/notifications/{id}/read
    @PutMapping("/{id}/read")
    public ResponseEntity<Void> markAsRead(@PathVariable Long id) {
        notificationService.markAsRead(id);
        return ResponseEntity.ok().build();
    }

    @PutMapping("/read-all/{username}")
    @PreAuthorize("#username == authentication.principal.username or hasAnyAuthority('MANAGER', 'ADMIN')")
    public ResponseEntity<Void> markAllAsRead(@PathVariable String username) {
        notificationService.markAllAsRead(username);
        return ResponseEntity.ok().build();
    }
}
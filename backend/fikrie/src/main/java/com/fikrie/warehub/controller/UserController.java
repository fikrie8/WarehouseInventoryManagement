package com.fikrie.warehub.controller;

import com.fikrie.warehub.datatransferobject.RequestRespondUser;
import com.fikrie.warehub.model.auth.Users;
import com.fikrie.warehub.service.UserService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@Slf4j
@RequestMapping("/user")
@RequiredArgsConstructor
public class UserController {

    private final UserService userService;

    @GetMapping("/get-user-info/{requestUsername}")
    @PreAuthorize("#requestUsername == authentication.principal.username or hasAnyAuthority('MANAGER', 'ADMIN', 'HUMAN_RESOURCE')")
    public ResponseEntity<RequestRespondUser> getUserInfo(@PathVariable(required = true) String requestUsername) {
        return ResponseEntity.ok(userService.getUserProfile(requestUsername));
    }

    @PutMapping("/reset-password")
    public ResponseEntity<RequestRespondUser> resetPassword(@RequestBody RequestRespondUser requestRespondUser) {
        return ResponseEntity.ok(userService.resetPassword(requestRespondUser));
    }

    @PutMapping("/update-user")
    public ResponseEntity<RequestRespondUser> updateUser(@RequestBody RequestRespondUser requestUpdateUser) {
        return ResponseEntity.ok(userService.updateUser(requestUpdateUser.getUsername(), requestUpdateUser.getUser()));
    }

    @GetMapping("/me")
    public ResponseEntity<RequestRespondUser> getCurrentUser(Authentication authentication) {
        return ResponseEntity.ok(userService.getCurrentUser(authentication.getName()));
    }

}

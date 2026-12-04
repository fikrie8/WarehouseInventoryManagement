package com.fikrie.warehub.Controller;

import com.fikrie.warehub.DataTransferObject.RequestRespondUser;
import com.fikrie.warehub.Service.UserService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@Slf4j
@RequiredArgsConstructor
public class UserRegisterLoginController {

    private final UserService userService;

    @PostMapping("/register")
    public ResponseEntity<RequestRespondUser> register(@RequestBody RequestRespondUser requestRespondUser) {
        return ResponseEntity.ok(userService.register(requestRespondUser));
    }

    @PostMapping("/login")
    public ResponseEntity<RequestRespondUser> login(@RequestBody RequestRespondUser requestRespondUser) {
        return ResponseEntity.ok(userService.login(requestRespondUser));
    }

    @PutMapping("/reset-password")
    public ResponseEntity<RequestRespondUser> resetPassword(@RequestBody RequestRespondUser requestRespondUser) {
        return ResponseEntity.ok(userService.resetPassword(requestRespondUser));
    }

}

package com.fikrie.warehub.service;

import com.fikrie.warehub.datatransferobject.NotificationEvent;
import com.fikrie.warehub.datatransferobject.RequestRespondUser;
import com.fikrie.warehub.model.auth.UserPrinciple;
import com.fikrie.warehub.model.auth.Users;
import com.fikrie.warehub.repository.auth.UserRepo;
import com.fikrie.warehub.util.LeaveQuotaHelper;
import com.fikrie.warehub.util.PasswordVerifier;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;

import java.util.*;

@Service
@Slf4j
@RequiredArgsConstructor
public class UserService {

    private final UserRepo userRepo;
    private final JwtService jwtService;
    private final LeaveQuotaHelper leaveQuotaHelper;
    private final AuthenticationManager authenticationManager;
    private BCryptPasswordEncoder encoder = new BCryptPasswordEncoder(12);
    @Value("${app.kafka.topic.notification:warehub-notifications}")
    private String notificationTopics;
    private final KafkaTemplate<String, NotificationEvent> kafkaTemplate;
    @Value("${app.frontend.url:http://localhost:5173}")
    private String frontendUrl;

    public RequestRespondUser register(RequestRespondUser userRegistrationRequest) {
        PasswordVerifier.verifyPasswordSecurity(userRegistrationRequest.getPassword());
        RequestRespondUser requestRespondUser = new RequestRespondUser();
        Users user = new Users();
        user.setUsername(userRegistrationRequest.getUsername());
        user.setPassword(encoder.encode(userRegistrationRequest.getPassword()));
        user.setRole(userRegistrationRequest.getRole());
        user.setDepartment(userRegistrationRequest.getDepartment());
        user.setEmail(userRegistrationRequest.getEmail());
        leaveQuotaHelper.applyDefaultBalances(user);
        Users userRegistered = userRepo.save(user);

        requestRespondUser.setUser(userRegistered);
        requestRespondUser.setStatusCode(200);
        requestRespondUser.setMessage("User has been registered successfully");

        return requestRespondUser;
    }

    public RequestRespondUser login(RequestRespondUser userLoginRequest) {
        RequestRespondUser requestRespondUser = new RequestRespondUser();
        authenticationManager.authenticate(
                new UsernamePasswordAuthenticationToken(userLoginRequest.getUsername(), userLoginRequest.getPassword()));
        Users user = userRepo.findByUsername(userLoginRequest.getUsername())
                                .orElseThrow(() -> new UsernameNotFoundException("User record not found in system : " + userLoginRequest.getUsername()));
        UserPrinciple userPrinciple = new UserPrinciple(user);
        var jwtToken = jwtService.generateToken(user);
        var refreshToken = jwtService.generateRefreshToken(new HashMap<>(), userPrinciple);

        requestRespondUser.setStatusCode(200);
        requestRespondUser.setToken(jwtToken);
        requestRespondUser.setUsername(user.getUsername());
        requestRespondUser.setRole(user.getRole());
        requestRespondUser.setEmail(user.getEmail());
        requestRespondUser.setRefreshToken(refreshToken);
        requestRespondUser.setUser(user);
        requestRespondUser.setExpirationTime("24Hrs");
        requestRespondUser.setMessage("Successfully Logged In");

        return requestRespondUser;
    }

    public RequestRespondUser resetPassword(RequestRespondUser requestRespondUserResetPassword) {
        PasswordVerifier.verifyPasswordSecurity(requestRespondUserResetPassword.getPassword());
        RequestRespondUser requestRespondUser = new RequestRespondUser();
        Users userToResetPassword = userRepo.findByUsername(requestRespondUserResetPassword.getUsername())
                .orElseThrow(() -> new UsernameNotFoundException("User not found in system for reset-password : " + requestRespondUserResetPassword.getUsername()));
        if(Objects.nonNull(requestRespondUserResetPassword.getPassword()) && !requestRespondUserResetPassword.getPassword().isEmpty()) {
            userToResetPassword.setPassword(encoder.encode(requestRespondUserResetPassword.getPassword()));
        }
        Users user = userRepo.save(userToResetPassword);

        requestRespondUser.setUser(user);
        requestRespondUser.setStatusCode(200);
        requestRespondUser.setMessage("User's password reset successfully");

        return requestRespondUser;
    }

    public RequestRespondUser getUserProfile(String requestUsername) {
        RequestRespondUser requestRespondUser = new RequestRespondUser();
        Users users = userRepo.findByUsername(requestUsername)
                            .orElseThrow(() -> new UsernameNotFoundException("Username not found: " + requestUsername));

        requestRespondUser.setUser(users);
        requestRespondUser.setStatusCode(200);
        requestRespondUser.setMessage("User with username : " + requestUsername + " found successfully");

        return requestRespondUser;
    }

    public RequestRespondUser getUserById(Integer requestUserById) {
        RequestRespondUser requestRespondUser = new RequestRespondUser();
        Users userById = userRepo.findById(requestUserById)
                                .orElseThrow(()-> new UsernameNotFoundException("User not found with ID : " + requestUserById));

        requestRespondUser.setUser(userById);
        requestRespondUser.setStatusCode(200);
        requestRespondUser.setMessage("User with id : " + requestUserById + " found successfully");

        return requestRespondUser;
    }

    public RequestRespondUser getAllUserInfo() {
        RequestRespondUser requestRespondUser = new RequestRespondUser();
        List<Users> listOfUsers = userRepo.findAll();

        requestRespondUser.setListOfUsers(listOfUsers);
        requestRespondUser.setStatusCode(200);
        requestRespondUser.setMessage("List of users found successfully");

        return requestRespondUser;
    }

    public RequestRespondUser updateUser(String username, Users requestUpdateUser) {
        RequestRespondUser requestRespondUser = new RequestRespondUser();
        Users oldUser = userRepo.findByUsername(username)
                            .orElseThrow(()-> new UsernameNotFoundException("User not found for update : " + username));

        Users newUpdatedUser = checkUserNewInformation(requestUpdateUser, oldUser);
        Users savedUser = userRepo.save(newUpdatedUser);
        requestRespondUser.setUsername(savedUser.getUsername());
        requestRespondUser.setFirstName(savedUser.getFirstName());
        requestRespondUser.setLastName(savedUser.getLastName());
        requestRespondUser.setEmail(savedUser.getEmail());
        requestRespondUser.setUser(savedUser);
        requestRespondUser.setStatusCode(200);
        requestRespondUser.setMessage("User updated successfully");

        return requestRespondUser;
    }

    public RequestRespondUser updateUserById(Integer requestUserId, Users requestUpdateUser) {
        RequestRespondUser requestRespondUser = new RequestRespondUser();
        Users oldUser = userRepo.findById(requestUserId)
                .orElseThrow(()-> new UsernameNotFoundException("User not found for update : " + requestUserId));

        Users newUpdatedUser = checkUserNewInformation(requestUpdateUser, oldUser);
        Users savedUser = userRepo.save(newUpdatedUser);
        requestRespondUser.setUsername(savedUser.getUsername());
        requestRespondUser.setFirstName(savedUser.getFirstName());
        requestRespondUser.setLastName(savedUser.getLastName());
        requestRespondUser.setEmail(savedUser.getEmail());
        requestRespondUser.setUser(savedUser);
        requestRespondUser.setStatusCode(200);
        requestRespondUser.setMessage("User updated successfully");

        return requestRespondUser;
    }

    public RequestRespondUser deleteUser(Integer requestUserById) {
        RequestRespondUser requestRespondUser = new RequestRespondUser();

        /*
           Performance Wise: Instead of using the commented code, the one that I wrote use a faster index verification.
           No entity mapping overhead!

           userRepo.findById(requestUserById)
                .orElseThrow(()-> new UsernameNotFoundException("username not found for delete : " + requestUserById));
        */

        if (!userRepo.existsById(requestUserById)) {
            throw new UsernameNotFoundException("User id not found for deletion : " + requestUserById);
        }

        userRepo.deleteById(requestUserById);
        requestRespondUser.setStatusCode(200);
        requestRespondUser.setMessage("User successfully deleted");

        return requestRespondUser;
    }

    public RequestRespondUser initiatePasswordReset(String email) {
        RequestRespondUser response = new RequestRespondUser();

        // Always return generic 200 OK even if email doesn't exist (prevents email enumeration attacks)
        userRepo.findByEmail(email).ifPresent(user -> {
            String token = java.util.UUID.randomUUID().toString();
            long fifteenMinute = 15L * 60 * 1000;
            user.setResetToken(token);
            user.setResetTokenExpiry(new Date(System.currentTimeMillis() + fifteenMinute));
            userRepo.save(user);

            String resetLink = frontendUrl + "/reset-password?token=" + token;

            NotificationEvent event = NotificationEvent.builder()
                    .eventId(java.util.UUID.randomUUID().toString())
                    .eventType("PASSWORD_RESET")
                    .recipientEmail(user.getEmail())
                    .recipientName(user.getUsername())
                    .subject("WareHub — Password Reset Request")
                    .templateData(Map.of(
                            "resetLink", resetLink,
                            "expiryMinutes", "15"
                    ))
                    .timestamp(java.time.Instant.now())
                    .build();

            kafkaTemplate.send(notificationTopics, user.getEmail(), event);
            log.info("Published PASSWORD_RESET event to Kafka for email={}", user.getEmail());
        });

        response.setStatusCode(200);
        response.setMessage("If an account with that email exists, a password reset link has been sent.");
        return response;
    }

    public RequestRespondUser confirmPasswordReset(String token, String newPassword) {
        PasswordVerifier.verifyPasswordSecurity(newPassword);
        RequestRespondUser response = new RequestRespondUser();

        if (token == null || token.isBlank()) {
            throw new IllegalArgumentException("Reset token is required.");
        }

        Users user = userRepo.findByResetToken(token)
                .orElseThrow(() -> new IllegalArgumentException("Invalid or already used password reset token."));

        if (user.getResetTokenExpiry() == null || user.getResetTokenExpiry().before(new Date())) {
            user.setResetToken(null);
            user.setResetTokenExpiry(null);
            userRepo.save(user);
            throw new IllegalArgumentException("Password reset token has expired. Please request a new link.");
        }

        user.setPassword(encoder.encode(newPassword));
        user.setResetToken(null);
        user.setResetTokenExpiry(null);
        userRepo.save(user);

        response.setStatusCode(200);
        response.setMessage("Password has been reset successfully. You can now log in.");
        return response;
    }

    public RequestRespondUser getCurrentUser(String username) {
        RequestRespondUser requestRespondUser = new RequestRespondUser();
        Users user = userRepo.findByUsername(username)
                .orElseThrow(() -> new RuntimeException("User not found"));
        requestRespondUser.setUsername(user.getUsername());
        requestRespondUser.setRole(user.getRole());
        requestRespondUser.setDepartment(user.getDepartment());
        requestRespondUser.setEmail(user.getEmail());
        requestRespondUser.setUser(user);
        requestRespondUser.setStatusCode(200);
        requestRespondUser.setMessage("Getting current user successfully");

        return requestRespondUser;
    }


    private Users checkUserNewInformation(Users requestUpdateUser, Users user) {
        if(Objects.nonNull(requestUpdateUser.getFirstName()) && !requestUpdateUser.getFirstName().isEmpty()) {
            user.setFirstName(requestUpdateUser.getFirstName());
        }
        if(Objects.nonNull(requestUpdateUser.getLastName()) && !requestUpdateUser.getLastName().isEmpty()) {
            user.setLastName(requestUpdateUser.getLastName());
        }
        if(Objects.nonNull(requestUpdateUser.getDepartment()) && !requestUpdateUser.getDepartment().isEmpty()) {
            user.setDepartment(requestUpdateUser.getDepartment());
        }
        if(Objects.nonNull(requestUpdateUser.getEmail()) && !requestUpdateUser.getEmail().isEmpty()) {
            user.setEmail(requestUpdateUser.getEmail());
        }
        return user;
    }
}

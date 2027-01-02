package com.fikrie.warehub.service;

import com.fikrie.warehub.model.auth.Notifications;
import com.fikrie.warehub.model.auth.Users;
import com.fikrie.warehub.repository.auth.NotificationRepo;
import com.fikrie.warehub.repository.auth.UserRepo;
import lombok.RequiredArgsConstructor;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
@RequiredArgsConstructor
public class NotificationService {

    private final NotificationRepo notificationRepo;
    private final UserRepo userRepo;
    private final SimpMessagingTemplate messagingTemplate;

    // Save to DB and push live WebSocket message to all Managers/Admins
    public void notifyManagers(String senderUsername, String message) {
        Notifications notifications = new Notifications();
        notifications.setRecipient("MANAGER_GROUP");
        notifications.setSenderUsername(senderUsername);
        notifications.setType("LEAVE_REQUEST");
        notifications.setMessage(message);

        Notifications saved = notificationRepo.save(notifications);

        // Matches stompClient.subscribe('/topic/manager-notifications') in Home.jsx
        messagingTemplate.convertAndSend("/topic/manager-notifications", saved);
    }

    // Save to DB and push live WebSocket message to a specific employee
    public void notifyUser(String username, String message) {
        Notifications notif = new Notifications();
        notif.setRecipient(username);
        notif.setType("LEAVE_UPDATE");
        notif.setMessage(message);

        Notifications saved = notificationRepo.save(notif);

        // Matches stompClient.subscribe('/topic/user-notifications/' + user.username) in Home.jsx
        messagingTemplate.convertAndSend("/topic/user-notifications/" + username, saved);
    }

    // Fetch initial notifications when Home.jsx mounts
    public List<Notifications> getUserNotifications(String username) {
        Users user = userRepo.findByUsername(username)
                .orElseThrow(() -> new RuntimeException("User not found: " + username));

        String role = user.getRole();
        List<Notifications> list;
        if ("MANAGER".equalsIgnoreCase(role) || "ADMIN".equalsIgnoreCase(role)) {
            list = notificationRepo.findByRecipientInOrderByCreatedAtDesc(
                    List.of(username, "MANAGER_GROUP"));
        } else {
            list = notificationRepo.findByRecipientOrderByCreatedAtDesc(username);
        }
        return list.stream()
                .filter( n-> n.getSenderUsername() == null || !n.getSenderUsername().equalsIgnoreCase(username))
                .toList();
    }

    // Mark notification as read when clicked in the dropdown
    public void markAsRead(Long id) {
        Notifications notif = notificationRepo.findById(id)
                .orElseThrow(() -> new RuntimeException("Notification not found"));
        notif.setRead(true);
        notificationRepo.save(notif);
    }

    public void markAllAsRead(String username) {
        List<Notifications> userNotifications = getUserNotifications(username);
        List<Notifications> unread = userNotifications.stream().filter(n ->!n.isRead()).toList();

        if(!unread.isEmpty()) {
            unread.forEach(n->n.setRead(true));
            notificationRepo.saveAll(unread);
        }
    }
}

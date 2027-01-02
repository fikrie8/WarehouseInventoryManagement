package com.fikrie.warehub.repository.auth;

import com.fikrie.warehub.model.auth.Notifications;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface NotificationRepo extends JpaRepository<Notifications, Long> {

    // Fetch notifications for a regular user
    List<Notifications> findByRecipientOrderByCreatedAtDesc(String recipient);

    // Fetch both personal notifications AND manager-wide alerts for MANAGER / ADMIN roles
    List<Notifications> findByRecipientInOrderByCreatedAtDesc(List<String> recipients);
}

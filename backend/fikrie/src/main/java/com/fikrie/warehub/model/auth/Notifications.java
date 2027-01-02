package com.fikrie.warehub.model.auth;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.persistence.*;
import lombok.Data;

import java.sql.Timestamp;
import java.text.SimpleDateFormat;
import java.util.Date;

@Entity
@Data
@Table(name = "notifications")
public class Notifications {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    // Target recipient username, or "MANAGER_GROUP" for all managers/admins
    @Column(nullable = false)
    private String recipient;

    @Column(name ="sender_username")
    private String senderUsername;

    // "LEAVE_REQUEST" (for managers) or "LEAVE_UPDATE" (for requester)
    @Column(nullable = false)
    private String type;

    @Column(nullable = false)
    private String message;

    // Maps cleanly to notif.read in React (avoids Lombok boolean "isRead" naming issues)
    @JsonProperty("read")
    @Column(name = "is_read", nullable = false)
    private boolean read = false;

    private String timestamp;

    private Date createdAt;

    @PrePersist
    protected void onCreate() {
        this.createdAt = new Timestamp(new Date().getTime());
        if (this.timestamp == null) {
            SimpleDateFormat simpleDateFormat = new SimpleDateFormat("dd MM yyyy, hh:mm a");
            this.timestamp = simpleDateFormat.format(this.createdAt);
        }
    }
}
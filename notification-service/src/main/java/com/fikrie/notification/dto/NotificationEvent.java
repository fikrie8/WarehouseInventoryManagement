package com.fikrie.notification.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.Map;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class NotificationEvent {
    private String eventId;
    private String eventType; // "PASSWORD_RESET", "INBOUND_REGISTERED", "OUTBOUND_REGISTERED", "LEAVE_APPLIED"
    private String recipientEmail;
    private String recipientName;
    private String subject;
    private Map<String, String> templateData;
    private Instant timestamp;
}
package com.fikrie.warehub.datatransferobject;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.Map;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class NotificationEvent {
    private String eventId;
    private String eventType; // e.g., "PASSWORD_RESET", "INBOUND_REGISTERED", "LEAVE_APPLIED"
    private String recipientEmail;
    private String recipientName;
    private String subject;
    private Map<String, String> templateData;
    private Instant timestamp;
}

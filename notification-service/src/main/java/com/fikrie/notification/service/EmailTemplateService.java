package com.fikrie.notification.service;

import com.fikrie.notification.dto.NotificationEvent;
import org.springframework.stereotype.Service;

import java.util.Map;

@Service
public class EmailTemplateService {

    public String buildHtmlBody(NotificationEvent event) {
        Map<String, String> data = event.getTemplateData() != null ? event.getTemplateData() : Map.of();
        String recipient = event.getRecipientName() != null ? event.getRecipientName() : "Team Member";

        return switch (event.getEventType()) {
            case "PASSWORD_RESET" -> """
                <div style="font-family: Arial, sans-serif; max-width: 600px; margin: auto; padding: 24px; border: 1px solid #e0e0e0; border-radius: 8px;">
                    <h2 style="color: #0d6efd;">WareHub Password Reset</h2>
                    <p>Hi <strong>%s</strong>,</p>
                    <p>We received a request to reset your WareHub account password. Click the button below to choose a new password:</p>
                    <p style="margin: 24px 0;">
                        <a href="%s" style="background-color: #0d6efd; color: #ffffff; padding: 12px 24px; text-decoration: none; border-radius: 6px; font-weight: bold;">
                            Reset Password
                        </a>
                    </p>
                    <p style="color: #666; font-size: 13px;">This link will expire in <strong>%s minutes</strong>. If you did not request this, you can safely ignore this email.</p>
                </div>
                """.formatted(
                    recipient,
                    data.getOrDefault("resetLink", "#"),
                    data.getOrDefault("expiryMinutes", "15")
            );

            case "INBOUND_REGISTERED", "OUTBOUND_REGISTERED" -> """
                <div style="font-family: Arial, sans-serif; max-width: 600px; margin: auto; padding: 24px; border: 1px solid #e0e0e0; border-radius: 8px;">
                    <h2 style="color: #198754;">WareHub Movement Alert (%s)</h2>
                    <p>Hi <strong>%s</strong>,</p>
                    <p>A new warehouse transaction has been recorded:</p>
                    <ul>
                        <li><strong>Reference:</strong> %s</li>
                        <li><strong>SKU:</strong> %s</li>
                        <li><strong>Quantity:</strong> %s</li>
                        <li><strong>Submitted By:</strong> %s</li>
                    </ul>
                </div>
                """.formatted(
                    event.getEventType(),
                    recipient,
                    data.getOrDefault("reference", "-"),
                    data.getOrDefault("sku", "-"),
                    data.getOrDefault("quantity", "-"),
                    data.getOrDefault("submittedBy", "-")
            );

            case "LEAVE_APPLIED" -> """
                <div style="font-family: Arial, sans-serif; max-width: 600px; margin: auto; padding: 24px; border: 1px solid #e0e0e0; border-radius: 8px;">
                    <h2 style="color: #fd7e14;">WareHub Leave Approval Request</h2>
                    <p>Hi <strong>%s</strong>,</p>
                    <p><strong>%s</strong> has submitted a leave request for <strong>%s</strong>.</p>
                    <p><a href="%s">Review Request in WareHub</a></p>
                </div>
                """.formatted(
                    recipient,
                    data.getOrDefault("employeeName", "An employee"),
                    data.getOrDefault("leaveDates", "-"),
                    data.getOrDefault("approvalLink", "#")
            );

            default -> """
                <div style="font-family: Arial, sans-serif; max-width: 600px; margin: auto; padding: 24px;">
                    <h3>WareHub Notification</h3>
                    <p>Hi %s,</p>
                    <p>%s</p>
                </div>
                """.formatted(recipient, event.getSubject());
        };
    }
}

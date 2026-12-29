package com.fikrie.notification.service;

import com.fikrie.notification.dto.NotificationEvent;
import jakarta.mail.internet.MimeMessage;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Service;

@Service
@Slf4j
@RequiredArgsConstructor
public class NotificationConsumer {

    private final JavaMailSender mailSender;
    private final EmailTemplateService templateService;

    @Value("${app.mail.from:noreply@warehub.local}")
    private String fromAddress;

    @KafkaListener(topics = "warehub-notifications", groupId = "warehub-notification-group")
    public void handleNotificationEvent(NotificationEvent event) {
        log.info("Received Kafka event [type={}, eventId={}, recipient={}]",
                event.getEventType(), event.getEventId(), event.getRecipientEmail());

        try {
            MimeMessage message = mailSender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(message, true, "UTF-8");

            helper.setFrom(fromAddress);
            helper.setTo(event.getRecipientEmail());
            helper.setSubject(event.getSubject() != null ? event.getSubject() : "WareHub Notification");
            helper.setText(templateService.buildHtmlBody(event), true);

            mailSender.send(message);
            log.info("Email sent successfully to {} for eventId={}", event.getRecipientEmail(), event.getEventId());
        } catch (Exception ex) {
            log.error("Failed to send email for eventId={}: {}", event.getEventId(), ex.getMessage(), ex);
            throw new RuntimeException("Email delivery failed, triggering Kafka retry", ex);
        }
    }
}

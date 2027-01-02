package com.fikrie.warehub.service;

import com.fikrie.warehub.datatransferobject.NotificationEvent;
import com.fikrie.warehub.model.auth.LeaveRequest;
import com.fikrie.warehub.model.auth.Users;
import com.fikrie.warehub.repository.auth.LeaveRequestRepo;
import com.fikrie.warehub.repository.auth.UserRepo;
import jakarta.transaction.Transactional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.text.SimpleDateFormat;
import java.time.Instant;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.Date;
import java.util.List;
import java.util.UUID;
import java.util.Map;

@Service
@Slf4j
@RequiredArgsConstructor
public class LeaveService {

    private final LeaveRequestRepo leaveRequestRepo;
    private final NotificationService notificationService;
    private final UserRepo userRepo;
    private final KafkaTemplate kafkaTemplate;

    @Value("${app.kafka.topic.notification:warehub-notifications}")
    private String notificationTopics;

    // 1. User submits leave -> Save & notify managers
    public LeaveRequest applyLeave(LeaveRequest request) {
        Users applicant = userRepo.findByUsername(request.getUsername())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "User not found"));
        int requestedDays = calculateLeaveBalance(request.getStartDate(), request.getEndDate());
        String leaveType = request.getLeaveType().toUpperCase();
        if ("ANNUAL".equals(leaveType) && requestedDays > applicant.getAnnualLeaveBalance()) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    String.format("Insufficient Annual Leave balance. Requested: %d days, Available: %d days.",
                            requestedDays, applicant.getAnnualLeaveBalance())
            );
        }
        if ("MEDICAL".equals(leaveType) && requestedDays > applicant.getMedicalLeaveBalance()) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    String.format("Insufficient Medical Leave balance. Requested: %d days, Available: %d days.",
                            requestedDays, applicant.getMedicalLeaveBalance())
            );
        }

        request.setStatus("PENDING");
        LeaveRequest saved = leaveRequestRepo.save(request);

        SimpleDateFormat sdf = new SimpleDateFormat("dd MMM yyyy");
        String dateRange = sdf.format(saved.getStartDate()) + " to " + sdf.format(saved.getEndDate());

        String msg = String.format("%s requested %s leave (%s)",
                saved.getUsername(), saved.getLeaveType(), dateRange);

        notificationService.notifyManagers(saved.getUsername(), msg);

        List<Users> approvers = userRepo.findByRoleIn(List.of("MANAGER", "ADMIN"));
        for(Users approver : approvers) {
            if(approver.getUsername().equalsIgnoreCase(saved.getUsername())) {
                continue;
            }
            if(approver.getEmail() != null && !approver.getEmail().isBlank()) {
                NotificationEvent event = NotificationEvent.builder()
                        .eventId(UUID.randomUUID().toString())
                        .eventType("LEAVE_APPLIED")
                        .recipientEmail(approver.getEmail())
                        .recipientName(approver.getFirstName() != null ? approver.getFirstName() : approver.getUsername())
                        .subject("New Leave Request from " + saved.getUsername())
                        .templateData(Map.of(
                                "employeeName", saved.getUsername(),
                                "leaveType", saved.getLeaveType(),
                                "dateRange", dateRange,
                                "reason", saved.getReason()
                        ))
                        .timestamp(Instant.now())
                        .build();

                kafkaTemplate.send(notificationTopics, event.getEventId(), event);
                log.info("Published LEAVE_APPLIED event for manager: {}",approver.getEmail());
            }
        }

        return saved;
    }

    // 2. Manager/Admin views all leave applications
    public List<LeaveRequest> getAllLeaves() {
        return leaveRequestRepo.findAllByOrderByCreatedAtDesc();
    }

    // 3. Regular user views their own leave history
    public List<LeaveRequest> getUserLeaves(String username) {
        return leaveRequestRepo.findByUsernameOrderByCreatedAtDesc(username);
    }

    @Transactional
    public LeaveRequest updateLeaveStatus(Long leaveId, String status, String reviewerUsername) {
        LeaveRequest leaveRequest = leaveRequestRepo.findById(leaveId)
                .orElseThrow(() -> new RuntimeException("Leave request not found"));

        if(leaveRequest.getUsername().equalsIgnoreCase(reviewerUsername)) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN,
                    "You cannot approve or reject your own leave request."
            );
        }
        String decision = status.toUpperCase();
        if ("APPROVED".equals(decision)) {
            Users applicant = userRepo.findByUsername(leaveRequest.getUsername())
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Applicant not found"));

            int days = calculateLeaveBalance(leaveRequest.getStartDate(), leaveRequest.getEndDate());
            String type = leaveRequest.getLeaveType().toUpperCase();

            if ("ANNUAL".equals(type)) {
                if (days > applicant.getAnnualLeaveBalance()) {
                    throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Applicant no longer has enough Annual Leave balance.");
                }
                applicant.setAnnualLeaveBalance(applicant.getAnnualLeaveBalance() - days);
                userRepo.save(applicant);
            } else if ("MEDICAL".equals(type)) {
                if (days > applicant.getMedicalLeaveBalance()) {
                    throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Applicant no longer has enough Medical Leave balance.");
                }
                applicant.setMedicalLeaveBalance(applicant.getMedicalLeaveBalance() - days);
                userRepo.save(applicant);
            }
        }
        leaveRequest.setStatus(decision);
        LeaveRequest updated = leaveRequestRepo.save(leaveRequest);

        SimpleDateFormat sdf = new SimpleDateFormat("dd MMM yyyy");
        String dateRange = sdf.format(updated.getStartDate()) + " to " + sdf.format(updated.getEndDate());

        String msg = String.format("Your %s leave (%s) has been %s.",
                updated.getLeaveType(), dateRange, updated.getStatus());

        notificationService.notifyUser(updated.getUsername(), msg);

        userRepo.findByUsername(updated.getUsername()).ifPresent( employee -> {
            if (employee.getEmail() != null && !employee.getEmail().isBlank()) {
                NotificationEvent notificationEvent = NotificationEvent.builder()
                        .eventId(UUID.randomUUID().toString())
                        .eventType("LEAVE_DECISION")
                        .recipientEmail(employee.getEmail())
                        .recipientName(employee.getFirstName() != null ? employee.getFirstName() : employee.getUsername())
                        .subject("Your leave has been " + updated.getStatus())
                        .templateData(Map.of(
                                "employeeName", updated.getUsername(),
                                "leaveType", updated.getLeaveType(),
                                "dateRange", dateRange,
                                "status", updated.getStatus()
                        ))
                        .timestamp(Instant.now())
                        .build();

                kafkaTemplate.send(notificationTopics, notificationEvent.getEventId(), notificationEvent);
                log.info("Published LEAVE_DECISION event for employee: {}", employee.getEmail());
            }
        });

        return updated;
    }

    private int calculateLeaveBalance(Date startDate, Date endDate) {
        var start = startDate.toInstant().atZone(ZoneId.systemDefault()).toLocalDate();
        var end = endDate.toInstant().atZone(ZoneId.systemDefault()).toLocalDate();
        long days = ChronoUnit.DAYS.between(start, end) + 1;
        if (days <= 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "End date must be on or after start date.");
        }
        return (int)days;
    }
}
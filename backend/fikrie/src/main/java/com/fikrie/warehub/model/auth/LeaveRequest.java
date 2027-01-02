package com.fikrie.warehub.model.auth;

import com.fasterxml.jackson.annotation.JsonFormat;
import jakarta.persistence.*;
import lombok.Data;

import java.sql.Timestamp;
import java.util.Date;

@Entity
@Data
@Table(name = "leave_requests")
public class LeaveRequest {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    // Matches leave.username in LeaveManagement.jsx
    @Column(nullable = false)
    private String username;

    // ANNUAL, MEDICAL, EMERGENCY, UNPAID
    @Column(nullable = false)
    private String leaveType;

    @JsonFormat(shape = JsonFormat.Shape.STRING, pattern = "yyyy-MM-dd")
    @Column(nullable = false)
    private Date startDate;

    @JsonFormat(shape = JsonFormat.Shape.STRING, pattern = "yyyy-MM-dd")
    @Column(nullable = false)
    private Date endDate;

    @Column(nullable = false, length = 500)
    private String reason;

    // PENDING, APPROVED, REJECTED
    @Column(nullable = false)
    private String status = "PENDING";

    private Date createdAt;

    @PrePersist
    protected void onCreate() {
        this.createdAt = new Timestamp(new Date().getTime());
        if (this.status == null) {
            this.status = "PENDING";
        }
    }
}
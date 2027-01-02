package com.fikrie.warehub.model.auth;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.persistence.*;
import lombok.Data;

import java.util.Date;

@Entity
@Data
@Table( name = "users",
        uniqueConstraints={
        @UniqueConstraint(columnNames = "id"),
        @UniqueConstraint(columnNames = "username")
})
public class Users {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(unique = true)
    private int id;
    @Column(unique = true)
    private String username;
    @JsonIgnore
    private String password;
    private String firstName;
    private String lastName;
    private String department;
    private String role;
    private String email;
    @JsonIgnore
    @Column(unique = true)
    private String resetToken;
    @JsonIgnore
    private Date resetTokenExpiry;
    @Column(name="annual_leave_balance", nullable = false)
    private int annualLeaveBalance;
    @Column(name="medical_leave_balance", nullable = false)
    private int medicalLeaveBalance;

}

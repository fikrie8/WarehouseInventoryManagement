package com.fikrie.warehub.util;

import com.fikrie.warehub.model.auth.Users;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public class LeaveQuotaHelper {

    @Value("${app.leave.user.annual:14}")
    private int userAnnual;

    @Value("${app.leave.user.medical:14}")
    private int userMedical;

    @Value("${app.leave.manager.annual:18}")
    private int managerAnnual;

    @Value("${app.leave.manager.medical:16}")
    private int managerMedical;

    @Value("${app.leave.admin.annual:21}")
    private int adminAnnual;

    @Value("${app.leave.admin.medical:18}")
    private int adminMedical;

    public void applyDefaultBalances(Users user) {
        String role = user.getRole() != null ? user.getRole().toUpperCase() : "USER";
        switch (role) {
            case "ADMIN" -> {
                user.setAnnualLeaveBalance(adminAnnual);
                user.setMedicalLeaveBalance(adminMedical);
            }
            case "MANAGER" -> {
                user.setAnnualLeaveBalance(managerAnnual);
                user.setMedicalLeaveBalance(managerMedical);
            }
            default -> {
                user.setAnnualLeaveBalance(userAnnual);
                user.setMedicalLeaveBalance(userMedical);
            }
        }
    }
}
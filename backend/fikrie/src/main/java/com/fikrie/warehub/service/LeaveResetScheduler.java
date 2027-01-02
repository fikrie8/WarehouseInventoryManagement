package com.fikrie.warehub.service;

import com.fikrie.warehub.model.auth.Users;
import com.fikrie.warehub.repository.auth.UserRepo;
import com.fikrie.warehub.util.LeaveQuotaHelper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Component
@Slf4j
@RequiredArgsConstructor
public class LeaveResetScheduler {

    private final UserRepo userRepo;
    private final LeaveQuotaHelper leaveQuotaHelper;

    // Runs at 00:00:00 on January 1st every year
    @Scheduled(cron = "0 0 0 1 1 ?")
    @Transactional
    public void resetAnnualLeaveBalances() {
        log.info("Running January 1st annual leave balance reset...");
        List<Users> allUsers = userRepo.findAll();

        for (Users user : allUsers) {
            leaveQuotaHelper.applyDefaultBalances(user);
        }

        userRepo.saveAll(allUsers);
        log.info("Successfully reset leave balances for {} users.", allUsers.size());
    }
}
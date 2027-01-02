package com.fikrie.warehub.repository.auth;

import com.fikrie.warehub.model.auth.LeaveRequest;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface LeaveRequestRepo extends JpaRepository<LeaveRequest, Long> {

    // Used by regular USER to view their own history (newest first)
    List<LeaveRequest> findByUsernameOrderByCreatedAtDesc(String username);

    // Used by MANAGER / ADMIN to view all employee applications (newest first)
    List<LeaveRequest> findAllByOrderByCreatedAtDesc();
}

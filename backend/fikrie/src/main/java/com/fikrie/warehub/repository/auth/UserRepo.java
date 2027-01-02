package com.fikrie.warehub.repository.auth;

import com.fikrie.warehub.model.auth.Users;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface UserRepo extends JpaRepository<Users, Integer> {

    Optional<Users> findByUsername(String username);
    Optional<Users> findByEmail(String email);
    Optional<Users> findByResetToken(String resetToken);
    List<Users> findByRole(String role);
    List<Users> findByRoleIn(List<String> roles);
}
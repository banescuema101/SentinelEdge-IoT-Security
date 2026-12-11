package com.sentineledge.management.repository;

import com.sentineledge.management.entity.User;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface UserRepository extends JpaRepository<User, UUID> {
    Optional<User> findByKeycloakId(String keycloakId);
    Optional<User> findByEmail(String email);

    // pt  ca un user sa poata fi promovat la company_admin dupa ce se aproba compania care a dat request.
    List<User> findByCompanyId(UUID companyId);
}
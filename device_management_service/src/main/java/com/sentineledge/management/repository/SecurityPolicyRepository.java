package com.sentineledge.management.repository;

import com.sentineledge.management.entity.SecurityPolicy;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.Optional;
import java.util.UUID;

public interface SecurityPolicyRepository extends JpaRepository<SecurityPolicy, UUID> {
    Optional<SecurityPolicy> findTopByOrderByPolicyVersionDesc();
    Optional<SecurityPolicy> findByPolicyVersion(Integer policyVersion);
}
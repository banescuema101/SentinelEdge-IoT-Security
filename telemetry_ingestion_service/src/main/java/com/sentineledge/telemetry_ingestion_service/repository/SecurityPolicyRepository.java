package com.sentineledge.telemetry_ingestion_service.repository;

import com.sentineledge.telemetry_ingestion_service.entity.SecurityPolicy;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface SecurityPolicyRepository extends JpaRepository<SecurityPolicy, UUID> {
    Optional<SecurityPolicy> findTopByOrderByPolicyVersionDesc();
    Optional<SecurityPolicy> findByPolicyVersion(Integer policyVersion);
}
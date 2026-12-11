package com.sentineledge.telemetry_ingestion_service.repository;

import com.sentineledge.telemetry_ingestion_service.entity.SecurityAlert;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface SecurityAlertRepository extends JpaRepository<SecurityAlert, UUID> {
//    List<SecurityAlert> findByDeviceCompanyIdOrderByDetectedAtDesc(UUID companyId);
//    List<SecurityAlert> findAllByOrderByDetectedAtDesc();
//    // for the threat feed:
//    List<SecurityAlert> findTop20ByOrderByDetectedAtDesc();
}
package com.sentineledge.telemetry_ingestion_service.repository;

import com.sentineledge.telemetry_ingestion_service.entity.IoTDevice;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface IoTDeviceRepository extends JpaRepository<IoTDevice, UUID> {
//    boolean existsByDeviceIdentifier(String deviceId);
//    List<IoTDevice> findByCompanyId(UUID companyId);
    Optional<IoTDevice> findByApiKeyHash(String apiKeyHash);
}

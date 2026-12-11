package com.sentineledge.management.repository;

import com.sentineledge.management.entity.IoTDevice;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface IoTDeviceRepository extends JpaRepository<IoTDevice, UUID> {
    boolean existsByDeviceIdentifier(String deviceId);
    List<IoTDevice> findByCompanyId(UUID companyId);
}

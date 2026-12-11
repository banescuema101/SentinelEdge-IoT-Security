package com.sentineledge.management.service;

import com.sentineledge.management.dto.*;
import com.sentineledge.management.entity.*;
import com.sentineledge.management.repository.*;
import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class ManagementService {

    private final CompanyRepository companyRepository;
    private final UserRepository userRepository;
    private final IoTDeviceRepository deviceRepository;
    private final SecurityPolicyRepository policyRepository;
    private final SecurityAlertRepository alertRepository;
    private final UserSyncService userSyncService;
    private final StringRedisTemplate redisTemplate;


    // se va extrage token-ul jwt trimis in header
    // cu .getOrCreateUser() voi crea/actualiza randul in postgreSQL. Caut in tabela
    // users duap keycloack_id. Daca e prima data cand utilizatorul acceseaza platforma, ii fac automat
    // insert in postgre.

    // si returnez profilul complet (toProfileResponse) -> adica trimit userului inapoi
    // json-ul cu id-ul intern din PostgreSQL, rolul si detalii despre compania din care
    // face parte (sau null daca inca nu a inrolat o companie)

    public UserProfileResponse syncUser(Jwt jwt) {
        User user = userSyncService.getOrCreateUser(jwt);
        return userSyncService.toProfileResponse(user);
    }

    public UserProfileResponse getCurrentUserProfile(Jwt jwt) {
        User user = userSyncService.getOrCreateUser(jwt);
        return userSyncService.toProfileResponse(user);
    }

    public List<AnonymizedThreatDto> getPublicThreatFeed() {
        List<SecurityAlert> recentAlerts = alertRepository.findTop20ByOrderByDetectedAtDesc();
        List<AnonymizedThreatDto> feed = new ArrayList<>();

        for (SecurityAlert alert : recentAlerts) {
            feed.add(new AnonymizedThreatDto(
                    alert.getAttackType(),
                    alert.getSeverity(),
                    alert.getConfidence(),
                    alert.getTargetPort(),
                    alert.getPacketRate(),
                    alert.getDetectedAt()
            ));
        }
        return feed;
    }

    public PublicStatsResponse getPublicStats() {
        long activeCompanies = companyRepository.findByStatus("ACTIVE").size();

        List<IoTDevice> devices = deviceRepository.findAll();
        long activeDevices = 0;
        long quarantinedDevices = 0;

        for (IoTDevice device : devices) {
            if ("ACTIVE".equals(device.getStatus())) {
                activeDevices++;
            } else if ("AUTO_QUARANTINED".equals(device.getStatus()) || "BANNED".equals(device.getStatus())) {
                quarantinedDevices++;
            }
        }

        List<SecurityAlert> alerts = alertRepository.findAll();
        Map<String, Long> attacksByType = new HashMap<>();

        for (SecurityAlert alert : alerts) {
            String type = alert.getAttackType();
            Long currentCount = attacksByType.getOrDefault(type, 0L);
            attacksByType.put(type, currentCount + 1);
        }

        return new PublicStatsResponse(activeCompanies, activeDevices, quarantinedDevices, alerts.size(), attacksByType);
    }

    @Transactional
    public Company enrollCompany(CompanyCreateRequest req, Jwt jwt) {
        User user = userSyncService.getOrCreateUser(jwt);
        if (user.getCompany() != null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Utilizatorul apartine deja unei companii.");
        }
        if (companyRepository.existsByNameOrCui(req.name(), req.cui())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "O companie cu acest nume sau CUI exista deja.");
        }

        Company company = companyRepository.save(Company.builder()
                .name(req.name())
                .cui(req.cui())
                .industry(req.industry())
                .email(req.email())
                .status("PENDING")
                .build());

        user.setCompany(company);
        userRepository.save(user);
        return company;
    }

    @Transactional
    public DeviceCreateResponse registerDevice(DeviceCreateRequest req, Jwt jwt) {
        User user = userSyncService.getOrCreateUser(jwt);
        Company company = user.getCompany();

        if (company == null || !"ACTIVE".equals(company.getStatus())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Compania nu este activa.");
        }
        if (deviceRepository.existsByDeviceIdentifier(req.deviceIdentifier())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Acest device_identifier exista deja.");
        }

        SecurityPolicy latestPolicy = getLatestPolicy();
        String rawApiKey = "sk_live_" + UUID.randomUUID().toString().replace("-", "");

        IoTDevice device = deviceRepository.save(IoTDevice.builder()
                .deviceIdentifier(req.deviceIdentifier())
                .apiKeyHash(sha256(rawApiKey))
                .company(company)
                .status("ACTIVE")
                .currentPolicyVersion(latestPolicy.getPolicyVersion())
                .build());

        return new DeviceCreateResponse(
                device.getId(),
                device.getDeviceIdentifier(),
                rawApiKey,
                device.getStatus(),
                device.getCurrentPolicyVersion()
        );
    }

    public List<IoTDevice> getCompanyDevices(Jwt jwt) {
        User user = userSyncService.getOrCreateUser(jwt);
        if (user.getCompany() == null) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Nu esti asociat unei companii.");
        }
        return deviceRepository.findByCompanyId(user.getCompany().getId());
    }

    @Transactional
    public void deleteDevice(UUID deviceId, Jwt jwt) {
        User user = userSyncService.getOrCreateUser(jwt);
        IoTDevice device = findDeviceAndVerifyCompany(deviceId, user);

        redisTemplate.delete("quarantine:" + device.getDeviceIdentifier());
        deviceRepository.delete(device);
    }

    public List<SecurityAlert> getCompanyAlerts(Jwt jwt) {
        User user = userSyncService.getOrCreateUser(jwt);
        if (user.getCompany() == null) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Nu esti asociat unei companii.");
        }
        return alertRepository.findByDeviceCompanyIdOrderByDetectedAtDesc(user.getCompany().getId());
    }

    @Transactional
    public IoTDevice resetQuarantine(UUID deviceId, Jwt jwt) {
        User user = userSyncService.getOrCreateUser(jwt);
        IoTDevice device = findDeviceAndVerifyCompany(deviceId, user);

        if ("BANNED".equals(device.getStatus())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Un device BANNED poate fi deblocat doar de PLATFORM_ADMIN.");
        }

        device.setStatus("ACTIVE");
        device.setConsecutiveAttacks(0);
        redisTemplate.delete("quarantine:" + device.getDeviceIdentifier());
        return deviceRepository.save(device);
    }

    public List<Company> getCompanies(String status) {
        if (status != null && !status.isBlank()) {
            return companyRepository.findByStatus(status.toUpperCase());
        }
        return companyRepository.findAll();
    }

    @Transactional
    public Company approveCompany(UUID companyId) {
        Company company = findCompanyById(companyId);
        company.setStatus("ACTIVE");
        Company savedCompany = companyRepository.save(company);

        List<User> companyUsers = userRepository.findByCompanyId(companyId);
        for (User u : companyUsers) {
            if ("VIEWER".equals(u.getRole())) {
                u.setRole("COMPANY_ADMIN");
                userRepository.save(u);
            }
        }
        return savedCompany;
    }

    @Transactional
    public Company rejectCompany(UUID companyId) {
        Company company = findCompanyById(companyId);
        company.setStatus("REJECTED");
        return companyRepository.save(company);
    }

    public SecurityPolicy getLatestPolicy() {
        Optional<SecurityPolicy> optionalPolicy = policyRepository.findTopByOrderByPolicyVersionDesc();
        if (optionalPolicy.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Nu exista politici.");
        }
        return optionalPolicy.get();
    }

    @Transactional
    public SecurityPolicy updatePolicy(PolicyUpdateRequest req) {
        int nextVersion = 1;
        Optional<SecurityPolicy> latestPolicy = policyRepository.findTopByOrderByPolicyVersionDesc();
        if (latestPolicy.isPresent()) {
            nextVersion = latestPolicy.get().getPolicyVersion() + 1;
        }

        SecurityPolicy policy = policyRepository.save(SecurityPolicy.builder()
                .policyVersion(nextVersion)
                .anomalyThreshold(req.anomalyThreshold())
                .maxConsecutiveAttacks(req.maxConsecutiveAttacks())
                .quarantineDurationSeconds(req.quarantineDurationSeconds())
                .blockedPorts(req.blockedPorts())
                .build());

        redisTemplate.delete("policy:active");
        return policy;
    }

    @Transactional
    public IoTDevice blockDevice(UUID deviceId) {
        IoTDevice device = findDeviceById(deviceId);
        device.setStatus("BANNED");
        redisTemplate.delete("quarantine:" + device.getDeviceIdentifier());
        return deviceRepository.save(device);
    }

    @Transactional
    public IoTDevice unblockDevice(UUID deviceId) {
        IoTDevice device = findDeviceById(deviceId);
        device.setStatus("ACTIVE");
        device.setConsecutiveAttacks(0);
        device.setQuarantineCount(0);
        redisTemplate.delete("quarantine:" + device.getDeviceIdentifier());
        return deviceRepository.save(device);
    }

    private Company findCompanyById(UUID companyId) {
        Optional<Company> optionalCompany = companyRepository.findById(companyId);
        if (optionalCompany.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Compania nu exista.");
        }
        return optionalCompany.get();
    }

    private IoTDevice findDeviceById(UUID deviceId) {
        Optional<IoTDevice> optionalDevice = deviceRepository.findById(deviceId);
        if (optionalDevice.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Dispozitivul nu exista.");
        }
        return optionalDevice.get();
    }

    private IoTDevice findDeviceAndVerifyCompany(UUID deviceId, User user) {
        IoTDevice device = findDeviceById(deviceId);
        if (user.getCompany() == null || !device.getCompany().getId().equals(user.getCompany().getId())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Nu ai acces la dispozitivele altei companii.");
        }
        return device;
    }

    private String sha256(String input) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(input.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 indisponibil", e);
        }
    }
}
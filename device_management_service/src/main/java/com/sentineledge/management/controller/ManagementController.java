package com.sentineledge.management.controller;

import com.sentineledge.management.dto.*;
import com.sentineledge.management.entity.*;
import com.sentineledge.management.service.ManagementService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
public class ManagementController {

    private final ManagementService managementService;

    // --- Autentificare si Profil ---
    @PostMapping("/users/sync")
    public UserProfileResponse syncUser(@AuthenticationPrincipal Jwt jwt) {
        return managementService.syncUser(jwt);
    }

    @GetMapping("/users/me")
    public UserProfileResponse getCurrentUser(@AuthenticationPrincipal Jwt jwt) {
        return managementService.getCurrentUserProfile(jwt);
    }

    // --- Accesibile public (VIEWER, COMPANY_ADMIN, PLATFORM_ADMIN) ---
    @GetMapping("/public/threat-feed")
    public List<AnonymizedThreatDto> getPublicThreatFeed() {
        return managementService.getPublicThreatFeed();
    }

    @GetMapping("/public/statistics")
    public PublicStatsResponse getPublicStatistics() {
        return managementService.getPublicStats();
    }

    @PostMapping("/companies/enroll")
    @ResponseStatus(HttpStatus.CREATED)
    public Company enrollCompany(@Valid @RequestBody CompanyCreateRequest req, @AuthenticationPrincipal Jwt jwt) {
        return managementService.enrollCompany(req, jwt);
    }

    // --- Zona companiei (doar COMPANY_ADMIN) ---
    @PostMapping("/devices")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasRole('COMPANY_ADMIN')")
    public DeviceCreateResponse registerDevice(@Valid @RequestBody DeviceCreateRequest req, @AuthenticationPrincipal Jwt jwt) {
        return managementService.registerDevice(req, jwt);
    }

    @GetMapping("/devices")
    @PreAuthorize("hasRole('COMPANY_ADMIN')")
    public List<IoTDevice> getDevices(@AuthenticationPrincipal Jwt jwt) {
        return managementService.getCompanyDevices(jwt);
    }

    @DeleteMapping("/devices/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasRole('COMPANY_ADMIN')")
    public void deleteDevice(@PathVariable UUID id, @AuthenticationPrincipal Jwt jwt) {
        managementService.deleteDevice(id, jwt);
    }

    @GetMapping("/company/alerts")
    @PreAuthorize("hasRole('COMPANY_ADMIN')")
    public List<SecurityAlert> getCompanyAlerts(@AuthenticationPrincipal Jwt jwt) {
        return managementService.getCompanyAlerts(jwt);
    }

    @PostMapping("/devices/{id}/reset-quarantine")
    @PreAuthorize("hasRole('COMPANY_ADMIN')")
    public IoTDevice resetQuarantine(@PathVariable UUID id, @AuthenticationPrincipal Jwt jwt) {
        return managementService.resetQuarantine(id, jwt);
    }

    // --- Administrarea platformei (doar PLATFORM_ADMIN) ---
    @GetMapping("/admin/companies")
    @PreAuthorize("hasRole('PLATFORM_ADMIN')")
    public List<Company> getCompanies(@RequestParam(required = false) String status) {
        return managementService.getCompanies(status);
    }

    @PatchMapping("/admin/companies/{id}/approve")
    @PreAuthorize("hasRole('PLATFORM_ADMIN')")
    public Company approveCompany(@PathVariable UUID id) {
        return managementService.approveCompany(id);
    }

    @PatchMapping("/admin/companies/{id}/reject")
    @PreAuthorize("hasRole('PLATFORM_ADMIN')")
    public Company rejectCompany(@PathVariable UUID id) {
        return managementService.rejectCompany(id);
    }

    @PutMapping("/admin/policies")
    @PreAuthorize("hasRole('PLATFORM_ADMIN')")
    public SecurityPolicy updatePolicy(@Valid @RequestBody PolicyUpdateRequest req) {
        return managementService.updatePolicy(req);
    }

    @PatchMapping("/admin/devices/{id}/block")
    @PreAuthorize("hasRole('PLATFORM_ADMIN')")
    public IoTDevice blockDevice(@PathVariable UUID id) {
        return managementService.blockDevice(id);
    }

    @PatchMapping("/admin/devices/{id}/unblock")
    @PreAuthorize("hasRole('PLATFORM_ADMIN')")
    public IoTDevice unblockDevice(@PathVariable UUID id) {
        return managementService.unblockDevice(id);
    }
}
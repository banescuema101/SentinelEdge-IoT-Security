package com.sentineledge.management.service;

import com.sentineledge.management.dto.UserProfileResponse;
import com.sentineledge.management.entity.Company;
import com.sentineledge.management.entity.User;
import com.sentineledge.management.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.Optional;

@Service
@RequiredArgsConstructor
public class UserSyncService {

    private final UserRepository userRepository;

    @Transactional
    public User getOrCreateUser(Jwt jwt) {
        String keycloakId = jwt.getSubject();
        String tokenRole = extractPrimaryRole(jwt);
        String email = resolveEmail(jwt);

        Optional<User> existingUser = userRepository.findByKeycloakId(keycloakId);
        if (existingUser.isPresent()) {
            User user = existingUser.get();
            if ("PLATFORM_ADMIN".equals(tokenRole) || "COMPANY_ADMIN".equals(tokenRole)) {
                user.setRole(tokenRole);
            }
            return userRepository.save(user);
        }
        Optional<User> existingUserByEmail = userRepository.findByEmail(email);
        if (existingUserByEmail.isPresent()) {
            User user = existingUserByEmail.get();
            user.setKeycloakId(keycloakId);
            if ("PLATFORM_ADMIN".equals(tokenRole) || "COMPANY_ADMIN".equals(tokenRole)) {
                user.setRole(tokenRole);
            }
            return userRepository.save(user);
        }
        User newUser = User.builder()
                .keycloakId(keycloakId)
                .email(resolveEmail(jwt))
                .role(tokenRole)
                .build();
        return userRepository.save(newUser);
    }

    public UserProfileResponse toProfileResponse(User user) {
        Company company = user.getCompany();
        if (company == null) {
            return new UserProfileResponse(
                    user.getId(),
                    user.getKeycloakId(),
                    user.getEmail(),
                    user.getRole(),
                    null,
                    null,
                    null
            );
        }
        return new UserProfileResponse(
                user.getId(),
                user.getKeycloakId(),
                user.getEmail(),
                user.getRole(),
                company.getId(),
                company.getName(),
                company.getStatus()
        );
    }

    private String resolveEmail(Jwt jwt) {
        String email = jwt.getClaimAsString("email");
        if (email != null) {
            return email;
        }
        return jwt.getClaimAsString("preferred_username") + "@local.dev";
    }

    private String extractPrimaryRole(Jwt jwt) {
        Map<String, Object> realmAccess = jwt.getClaimAsMap("realm_access");
        if (realmAccess == null || !(realmAccess.get("roles") instanceof List<?> roles)) {
            return "VIEWER";
        }
        if (roles.contains("PLATFORM_ADMIN")) {
            return "PLATFORM_ADMIN";
        }
        if (roles.contains("COMPANY_ADMIN")) {
            return "COMPANY_ADMIN";
        }
        return "VIEWER";
    }
}
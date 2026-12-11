package com.sentineledge.management.repository;

import com.sentineledge.management.entity.Company;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.UUID;

public interface CompanyRepository extends JpaRepository<Company, UUID> {
    boolean existsByNameOrCui(String name, String cui);
    List<Company> findByStatus(String status);
}
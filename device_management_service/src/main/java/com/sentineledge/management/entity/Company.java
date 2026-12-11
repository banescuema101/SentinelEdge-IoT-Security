package com.sentineledge.management.entity;

import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;
import java.util.UUID;

@Entity
@Table(name = "companies")
@Getter @Setter
@NoArgsConstructor @AllArgsConstructor
@Builder
public class Company {
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(nullable = false, unique = true)
    private String name;

    @Column(nullable = false, unique = true, length = 50)
    private String cui;

    @Column(nullable = false, length = 100)
    private String industry;

    @Column(nullable = false)
    private String email;

    @Column(nullable = false, length = 30)
    // Cu Builder.Default
    // ii spun lui lombook sa pastreze valoarea implicita specificicata aici
    // de mine in clasa
    @Builder.Default
    private String status = "PENDING";

    @Column(name = "created_at", nullable = false, updatable = false)
    @Builder.Default
    private LocalDateTime createdAt = LocalDateTime.now();

}

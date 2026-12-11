CREATE EXTENSION IF NOT EXISTS "uuid-ossp";

CREATE TABLE IF NOT EXISTS companies (
    id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    name VARCHAR(255) UNIQUE NOT NULL,
    cui VARCHAR(50) UNIQUE NOT NULL,
    industry VARCHAR(100) NOT NULL,
    email VARCHAR(255) NOT NULL,
    status VARCHAR(30) NOT NULL DEFAULT 'PENDING',
    created_at TIMESTAMP NOT NULL DEFAULT NOW()
);

CREATE TABLE IF NOT EXISTS users (
    id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    keycloak_id VARCHAR(255) UNIQUE NOT NULL,
    email VARCHAR(255) UNIQUE NOT NULL,
    role VARCHAR(30) NOT NULL DEFAULT 'VIEWER',
    company_id UUID NULL REFERENCES companies(id) ON DELETE SET NULL
    );

CREATE TABLE IF NOT EXISTS security_policies (
    id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    policy_version INT UNIQUE NOT NULL,
    anomaly_threshold DOUBLE PRECISION NOT NULL,
    max_consecutive_attacks INT NOT NULL,
    quarantine_duration_seconds INT NOT NULL,
    blocked_ports VARCHAR(500) NOT NULL,
    updated_at TIMESTAMP NOT NULL DEFAULT NOW()
    );

CREATE TABLE IF NOT EXISTS iot_devices (
    id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    device_identifier VARCHAR(255) UNIQUE NOT NULL,
    api_key_hash VARCHAR(255) UNIQUE NOT NULL,
    company_id UUID NOT NULL REFERENCES companies(id) ON DELETE CASCADE,
    status VARCHAR(30) NOT NULL DEFAULT 'ACTIVE',
    consecutive_attacks INT NOT NULL DEFAULT 0,
    quarantine_count INT NOT NULL DEFAULT 0,
    current_policy_version INT NOT NULL REFERENCES security_policies(policy_version),
    created_at TIMESTAMP NOT NULL DEFAULT NOW()
    );

CREATE TABLE IF NOT EXISTS security_alerts (
    id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    device_id UUID NOT NULL REFERENCES iot_devices(id) ON DELETE CASCADE,
    attack_type VARCHAR(100) NOT NULL,
    confidence DOUBLE PRECISION NOT NULL,
    severity VARCHAR(30) NOT NULL,
    source_ip VARCHAR(50) NOT NULL,
    target_port INT NOT NULL,
    packet_rate DOUBLE PRECISION NOT NULL,
    detected_at TIMESTAMP NOT NULL DEFAULT NOW()
    );

INSERT INTO security_policies (
    policy_version,
    anomaly_threshold,
    max_consecutive_attacks,
    quarantine_duration_seconds,
    blocked_ports
) VALUES (
1,
0.85,
3,
60,
'[21, 23, 445, 3306, 5432]'
) ON CONFLICT (policy_version) DO NOTHING;
# SentinelEdge IoT — Real-Time Cyber Threat Intelligence & Autonomous Mitigation

**SentinelEdge IoT** is a distributed, multi-tenant B2B backend platform designed to monitor IoT edge gateways in real time, detect network anomalies and autonomously mitigate cyberattacks before they propagate across enterprise infrastructure.

Organizations (smart buildings, factories, hospitals) onboard their edge gateways to stream network telemetry, receive automated protection (rate limiting, TTL-based auto-quarantine, email incident alerts) and synchronize global security policies. The platform also exposes a public, anonymized threat intelligence feed.

---

## Tech Stack

* **Backend Microservices:** Java 21, Spring Boot 3, Spring Security (OAuth2 Resource Server / JWT), Spring Data JPA
* **Identity & Access Management:** Keycloak (OIDC / RBAC)
* **Data & Distributed State:** PostgreSQL, Redis (distributed locking, atomic rate limiting, caching, Pub/Sub)
* **Orchestration & Networking:** Docker Swarm (`docker-stack.yml`) with isolated internal overlay networks
* **Observability:** Spring Boot Actuator, Prometheus, Grafana
* **Edge Simulation:** Python (`iot_simulator` simulating normal and malicious gateway traffic)

---

## System Architecture

![System Architecture](docs/architecture.png)

The platform runs as a multi-service stack on **Docker Swarm**, separating external ingress from internal data storage and observability metrics across three overlay networks:

* **`frontend_network`**: Exposes external entry points (`telemetry-ingestion-service`, `device-management-service`, `Keycloak` and `Grafana`).
* **`data_network` (`internal: true`)**: Isolates `PostgreSQL` and `Redis` so only the Java backend services can reach them—neither Keycloak nor external clients have direct access to the database or cache.
* **`monitoring_network` (`internal: true`)**: Connects Spring Boot Actuator endpoints (`/actuator/prometheus`) exclusively to `Prometheus` and `Grafana`.

### Microservices Overview

| Service | Replicas | Responsibility                                                                                                                                                   |
| :--- | :---: |:-----------------------------------------------------------------------------------------------------------------------------------------------------------------|
| **`device-management-service`** | 1 | Handles user/company onboarding, Keycloak identity sync, device lifecycle, RBAC endpoints and global security policy management.                                 |
| **`telemetry-ingestion-service`** | 3 | Horizontally scaled ingestion engine processing `POST /api/telemetry` traffic, enforcing rate limits, evaluating threat policies and triggering auto-quarantine. |
| **`alert-notification-service`** | 1 | Asynchronous event consumer subscribed to Redis Pub/Sub that dispatches SMTP email alerts to company administrators upon quarantine events.                      |
| **`iot_simulator`** | Client | Multi-threaded Python client emulating multiple IoT edge gateways sending normal and attack payloads (`X-API-KEY` authenticated).                                |

---

## Engineering Highlights & Concurrency Design

Scaling `telemetry-ingestion-service` to **3 replicas** behind Docker Swarm's ingress load balancer introduces classic distributed systems challenges. SentinelEdge solves them at the data and cache layer:

1. **Race-Condition-Free State Transitions (Distributed Locking)**
   When a compromised gateway floods the API with malicious packets, requests hit all 3 replicas simultaneously. To prevent concurrent replicas from reading stale consecutive-attack counters and firing duplicate quarantine transitions or emails, state updates acquire a distributed lock in Redis (`SET lock:device:{deviceId} NX EX`).
2. **Global Rate Limiting Across Replicas**
   Instead of in-memory counters per container, request throttling uses atomic Redis operations (`INCR` + `EXPIRE` on `ratelimit:{deviceId}`) over a 60-second sliding window, enforcing `429 Too Many Requests` globally regardless of which replica handles the request.
3. **Autonomous Quarantine & Escalation Engine**
    * **Low / Medium severity:** Logged in `security_alerts` for auditing and public statistics without interrupting gateway traffic.
    * **High severity / Consecutive threshold reached:** Places a TTL key (`quarantine:{deviceId}`) in Redis and transitions the device to `AUTO_QUARANTINED`. While active, all telemetry packets from that gateway are rejected with `403 Forbidden`. Once the TTL expires (or an admin triggers a manual reset), traffic resumes automatically.
    * **Critical severity / Repeated quarantines:** Automatically escalates the gateway to `BANNED` (permanent block requiring `PLATFORM_ADMIN` intervention) and dynamically appends the targeted port to the active policy's `blockedPorts`.
4. **Zero-Stale Policy Synchronization (`@Cacheable` / `@CacheEvict`)**
   All 3 ingestion replicas read the active security policy (`policy:active`) and public threat metrics (`statistics:public`) from Redis. Updating global thresholds via `PUT /api/admin/policies` evicts the shared cache entry, forcing the next request on any replica to reload the latest policy version from PostgreSQL.
5. **Asynchronous Alerting (Redis Pub/Sub)**
   Telemetry ingestion stays decoupled from slow SMTP I/O. When a gateway enters quarantine, the ingestion replica persists the alert, increments Prometheus counters and publishes a JSON event to the `security_alerts` Redis channel for `alert-notification-service` to process asynchronously.

---

## Security & Role-Based Access Control (RBAC)

### User Authentication & Multi-Tenancy (Keycloak + Spring Security)
* Users authenticate via **Keycloak** (OIDC/JWT). On the first API call, `UserSyncService` automatically provisions or reconciles the user's profile in PostgreSQL using the JWT `sub` (`keycloak_id`) and email claims.
* Method-level security (`@PreAuthorize`) and tenant ownership checks enforce strict isolation across three roles:
    * **`VIEWER`**: Read-only access to anonymized global threat feeds and statistics; can submit a company enrollment request (`POST /api/companies/enroll`).
    * **`COMPANY_ADMIN`**: Scoped strictly to their own organization. Registers edge gateways, views private company alerts and resets false-positive auto-quarantines. Cross-company access returns `403 Forbidden`.
    * **`PLATFORM_ADMIN`**: Approves/rejects company KYB enrollment requests (promoting the applicant from `VIEWER` to `COMPANY_ADMIN`), updates global detection thresholds and manages permanent `BANNED` states.

### Edge Gateway Authentication
* Each registered gateway receives a one-time API key (`X-API-KEY`), stored in PostgreSQL strictly as a **SHA-256 hash** (`api_key_hash`) bound to its parent `company_id`.

---

## Database Schema (PostgreSQL)

![Database Schema](docs/database-schema.png)

* **`companies`**: Organization details (`cui`, `name`, `industry`, `contact_email`) and KYB onboarding status (`PENDING`, `ACTIVE`, `REJECTED`).
* **`users`**: Platform accounts linked via `keycloak_id`, assigned `role` and nullable `company_id`.
* **`iot_devices`**: Registered gateways with `api_key_hash`, operational `status` (`ACTIVE`, `AUTO_QUARANTINED`, `BANNED`), `consecutive_attacks`, `quarantine_count` and `current_policy_version`.
* **`security_alerts`**: Detected incidents storing `attack_type`, `severity` (`LOW`, `MEDIUM`, `HIGH`, `CRITICAL`), `confidence` score, `source_ip`, `target_port` and `packet_rate`.
* **`security_policies`**: Versioned global detection rules (`anomaly_threshold`, `max_consecutive_attacks`, `quarantine_duration_seconds` and JSON-serialized `blocked_ports`).

---

## REST API Overview

### Authentication & Public Threat Intelligence
* `POST /api/users/sync` — Synchronize Keycloak JWT profile with PostgreSQL
* `GET /api/users/me` — Retrieve current user profile, role and company
* `GET /api/public/threat-feed` — Anonymized global feed of recent attacks (Redis cached)
* `GET /api/public/statistics` — Aggregated platform-wide attack metrics (Redis cached)
* `POST /api/companies/enroll` — Submit a new organization onboarding request (`PENDING`)

### Company Administration (`COMPANY_ADMIN`)
* `POST /api/devices` — Register a new edge gateway and generate its `X-API-KEY`
* `GET /api/devices` — List all gateways belonging to the authenticated admin's company
* `DELETE /api/devices/{id}` — Remove a company gateway
* `GET /api/company/alerts` — Retrieve detailed security alerts for the company
* `POST /api/devices/{id}/reset-quarantine` — Manually release a gateway from `AUTO_QUARANTINED`

### Platform Governance (`PLATFORM_ADMIN`)
* `GET /api/admin/companies?status=PENDING` — List organizations awaiting approval
* `PATCH /api/admin/companies/{id}/approve` | `/reject` — Approve (promotes user to `COMPANY_ADMIN`) or reject enrollment
* `PUT /api/admin/policies` — Publish a new global security policy version and invalidate Redis cache
* `PATCH /api/admin/devices/{id}/block` | `/unblock` — Permanently ban or unban a compromised gateway

### Edge Telemetry Ingestion (`X-API-KEY`)
* `POST /api/telemetry` — Ingest real-time gateway telemetry packets
* `GET /api/devices/sync-policy` — Fetch the latest active security policy version

---

## Getting Started

### 1. Build the Microservice Images
From the project root directory:
```bash
docker build -t sentineledge/device-management-service:1.0 ./device_management_service
docker build -t sentineledge/telemetry-ingestion-service:1.0 ./telemetry_ingestion_service
docker build -t sentineledge/alert-notification-service:1.0 ./alert_notification_service

```

### 2. Deploy the Stack on Docker Swarm
```bash
docker swarm init
docker stack deploy -c docker-stack.yml sentineledge
```

### 3. Default Keycloak Accounts (Pre-seeded Realm)
* **Platform Admin:** `admin_platform`
* **Company Admin:** `manager` (`manager@companie1.ro`)
* **Viewer:** `viewer`

### 4. Run the IoT Gateway Simulator
```bash
cd iot_simulator
pip install -r requirements.txt
python simulator.py
```

### 5. Try the REST API

To walk through every endpoint end to end, run the demo script from the project root:

```powershell
./demo.ps1
```

It authenticates each role against Keycloak, onboards a company, registers a gateway and drives a full attack-to-quarantine-to-ban scenario, printing the result of each call.

### 6. Run the Postman Collection

Prefer Postman? The `postman/` folder has a ready-to-run collection with assertions on every request.

1. Open Postman and import both files from `postman/`:
   * `SentinelEdge-IoT.postman_collection.json`
   * `SentinelEdge-IoT.postman_environment.json`
2. Pick the **SentinelEdge IoT - Local** environment from the dropdown (top right).
3. Open the collection, click **Run**, and start the Collection Runner.

Keep the folders in order. The runner fetches a token for each role, onboards and approves a company, registers a gateway, then drives the telemetry quarantine and ban flow before cleaning up. You can re-run it as many times as you like, it generates a fresh company and device each pass.
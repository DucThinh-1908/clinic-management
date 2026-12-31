# CarePlus Clinic — Multi-Role Clinic Management System

![Java](https://img.shields.io/badge/Java-21-orange?logo=openjdk)
![Spring Boot](https://img.shields.io/badge/Spring%20Boot-4.1-brightgreen?logo=springboot)
![React](https://img.shields.io/badge/React-19-61DAFB?logo=react)
![TypeScript](https://img.shields.io/badge/TypeScript-7.0-3178C6?logo=typescript)
![PostgreSQL](https://img.shields.io/badge/PostgreSQL-16-4169E1?logo=postgresql)
![Apache Kafka](https://img.shields.io/badge/Apache%20Kafka-KRaft-231F20?logo=apachekafka)
![Keycloak](https://img.shields.io/badge/Keycloak-24-4D4D4D?logo=keycloak)
![Kong](https://img.shields.io/badge/Kong%20Gateway-3.6-003459?logo=kong)
![Docker](https://img.shields.io/badge/Docker-Compose-2496ED?logo=docker)
![GitLab CI/CD](https://img.shields.io/badge/GitLab-CI%2FCD-FC6D26?logo=gitlab)

A full-stack, enterprise-grade clinic management platform designed for end-to-end clinical and administrative operations across **9 user roles**. Built with **Spring Boot (Java 21)**, **React/TypeScript**, and **PostgreSQL 16**, featuring **Keycloak SSO**, **Kong API Gateway RBAC**, **HashiCorp Vault**, **Apache Kafka** event-driven processing, **Docker Compose**, and **GitLab CI/CD**.

---

## Key Features & Role Matrix

The system covers the complete patient journey from online booking to examination, dispensation, and consolidated billing across **16 frontend pages**, **15 REST controllers**, and **37 normalized (3NF) tables**:

| Role (`code`) | Actor | Core Responsibilities & Modules |
| :--- | :--- | :--- |
| `patient` | **Patient** | Online appointment booking, personal medical history, prescriptions, and invoices |
| `receptionist` | **Receptionist** | Walk-in & appointment check-in, patient profile registration, priority queue ticketing |
| `nurse` | **Nurse** | Patient triage, vital signs recording (BP, heart rate, SpO2, BMI), queue calling |
| `doctor` | **Doctor** | Clinical examination, EMR & ICD-10 diagnosis, lab orders, prescriptions, follow-up scheduling |
| `technician` | **Lab Technician** | Paraclinical order processing (blood tests, X-ray, ultrasound), results & attachments |
| `pharmacist` | **Pharmacist** | Medicine catalog, batch & expiry tracking (FEFO), stock alerts, prescription dispensation |
| `cashier` | **Cashier** | Consolidated invoicing (consultation + lab + medicine), insurance/discount, multi-method payment & refunds |
| `manager` | **Clinic Manager** | Staff directory, departments & rooms, shift scheduling, leave/swap approvals, service pricing, analytics |
| `admin` | **System Admin** | User account management, Keycloak sync, RBAC roles/permissions (12 permissions), medical record audit logs |

---

## System Architecture

```mermaid
flowchart LR
    Client["Browser (React + TypeScript)"] --> Caddy["Caddy Reverse Proxy\n(Auto HTTPS / TLS)"]
    Caddy -->|Web & API| Kong["Kong API Gateway\n(14 Services, JWT signature check, rate limit)"]
    Caddy -->|SSO Login| Keycloak["Keycloak 24\n(OAuth2 / OIDC + PKCE)"]
    Kong --> App["Spring Boot Backend\n(Java 21, REST API + SPA)"]
    App --> PG["PostgreSQL 16\n(clinic_db, keycloak_db, kong)"]
    Keycloak --> PG
    Kong --> PG
    App --> Vault["HashiCorp Vault\n(Centralized DB Secrets)"]
    App -->|"clinic.examination.completed"| Kafka["Apache Kafka (KRaft)"]
    Kafka -->|"billing-auto-invoice-group"| BillingConsumer["Billing Auto-Invoice Consumer"]
    Kafka -->|"pharmacy-auto-prep-group"| PharmacyConsumer["Pharmacy Prep Consumer"]
```

### Technical Highlights

- **API Gateway role gate and rate limiting (`setup-kong-rbac.js`):** Kong's `jwt` plugin verifies the signature and expiry of every Keycloak token with the realm's public key; a small Lua `post-function` then reads roles and permissions from the verified token only and checks them against the `allow:<name>` tags of each of the **14 gateway services** (multi-role accounts pass if any role is allowed). Requests are rate limited per client IP, with a stricter limit on the public contact form. Kong is a coarse first gate; detailed authorization stays in the application.
- **Event-Driven Clinical Workflow (`Apache Kafka`):** Completing an encounter in `MedicalExaminationService` publishes an event to `clinic.examination.completed`. Independent consumer groups (`billing-auto-invoice-group` and `pharmacy-auto-prep-group`) asynchronously generate consolidated invoices and prepare prescriptions without blocking clinical operations.
- **Centralized Secret Management (`HashiCorp Vault`):** `VaultEnvironmentPostProcessor` loads the database, Keycloak admin and SMTP credentials from Vault (KV v2) before the application starts. In production Vault runs in server mode with encrypted storage on disk and an audit log; the application signs in with **AppRole**, receives a 10-minute token limited by a read-only policy to its own secret path, and refuses to start if Vault cannot supply the secrets (`vault/entrypoint.sh`, `vault/clinic-app-policy.hcl`). Local development uses a dev-mode Vault with a fixed token and falls back to `application.properties` when Vault is not running.
- **Normalized PostgreSQL 16 Schema (`database/`):** 37 3NF tables with `GENERATED BY DEFAULT AS IDENTITY`, `CHECK` constraints, automated `updated_at` triggers, identity sequence synchronization, and type-safe `JpaSpecificationExecutor` dynamic queries.

---

## Tech Stack

| Layer | Technologies |
| :--- | :--- |
| **Backend** | Java 21, Spring Boot 4.1, Spring Web, Spring Security (OAuth2 Resource Server), Spring Data JPA, Hibernate, Spring Kafka |
| **Frontend** | React 19, TypeScript, Vite, React Router 7, Lucide React, `keycloak-js` |
| **Database** | PostgreSQL 16 (37 tables, 3NF, triggers, indexes) |
| **Security & Gateway** | Keycloak 24 (SSO, OIDC + PKCE, Google Identity Provider), Kong API Gateway 3.6 (JWT verification, role gate, rate limiting), HashiCorp Vault 1.15 |
| **Messaging** | Apache Kafka (KRaft mode), Kafka UI |
| **DevOps & CI/CD** | Docker (multi-stage build), Docker Compose, Caddy 2 (automated HTTPS), GitLab CI/CD (self-hosted Runner & Container Registry) |

---

## Project Structure

```text
clinic-management/
├── frontend/                           # React 19 + TypeScript + Vite SPA
│   ├── src/
│   │   ├── components/                 # Navbar, Topbar, Footer, ProtectedRoute, Modals
│   │   ├── pages/                      # 16 pages covering public portal & 9 clinical/admin modules
│   │   ├── keycloak.ts                 # Dynamic Keycloak OIDC configuration (local & VPS)
│   │   └── main.tsx                    # Global fetch interceptor attaching JWT & role headers
│   └── package.json
├── src/main/java/com/clinic/clinic_management/
│   ├── config/                         # SecurityConfig, JwtAuthConverter, KafkaConfig, VaultEnvironmentPostProcessor
│   ├── controller/                     # 15 REST Controllers & SPA WebController
│   ├── dto/                            # Request / Response DTOs
│   ├── entity/                         # 34 JPA Entities
│   ├── kafka/                          # ExaminationCompletedEvent, ClinicEventProducer, ClinicRealtimeConsumers
│   ├── repository/                     # Spring Data JPA Repositories & Specifications
│   └── service/                        # 12 Business Services
├── database/
│   ├── schema.sql                      # PostgreSQL 16 DDL (37 tables, triggers, indexes)
│   ├── seed_data.sql                   # Initial seed data + identity sequence sync
│   ├── init_database.sql               # Single-step full schema & seed import script
│   ├── postgres-init-multi.sh          # Multi-DB initializer for Docker (clinic_db, keycloak_db, kong)
│   └── README.md                       # Database design & role matrix documentation
├── setup-keycloak-rbac.js              # Idempotent Keycloak bootstrap (realm, client, roles, permissions, users)
├── setup-kong-rbac.js                  # Idempotent Kong bootstrap (JWT check, role gate, rate limits, 14 services)
├── Dockerfile                          # Multi-stage build (Node 20 -> Maven/JDK 21 -> JRE 21 Alpine)
├── docker-compose.keycloak.yml         # Local development infrastructure (Keycloak, Vault, Kong, Kafka, Kafka UI)
├── docker-compose.prod.yml             # Production stack optimized for 4 GB RAM VPS (consolidated PostgreSQL + Caddy)
├── Caddyfile                           # Reverse proxy & automatic Let's Encrypt HTTPS config
├── .gitlab-ci.yml                      # 3-stage GitLab CI/CD pipeline (test -> build -> deploy)
└── DEPLOY_RUNBOOK.md                   # Complete VM/VPS deployment, backup, rollback & troubleshooting runbook
```

---

## Getting Started (Local Development)

### Prerequisites
- **Java 21** (JDK 21)
- **Node.js 20+** & npm
- **PostgreSQL 16**
- **Docker** & **Docker Compose**

### 1. Initialize PostgreSQL Database
Create the `clinic_db` database and import the schema & seed data:
```powershell
psql -U postgres -c "CREATE DATABASE clinic_db;"
psql -U postgres -d clinic_db -f database/init_database.sql
```
*(Verify credentials in `src/main/resources/application.properties` or via environment variables `DB_URL`, `DB_USERNAME`, `DB_PASSWORD`.)*

### 2. Start Local Infrastructure (Keycloak, Vault, Kong, Kafka)
```powershell
docker compose -f docker-compose.keycloak.yml up -d
```
Wait ~20 seconds for Keycloak & Kong to initialize, then bootstrap roles, permissions, and gateway routes:
```powershell
node setup-keycloak-rbac.js
node setup-kong-rbac.js
```

### 3. Run Backend & Frontend
- **Backend (Spring Boot — Port `8080`):**
  ```powershell
  ./mvnw spring-boot:run
  ```
- **Frontend (Vite Dev Server — optional for live reload):**
  ```powershell
  cd frontend
  npm install
  npm run dev
  ```

### Local Service Endpoints
- **Web Application (via Kong Gateway):** `http://localhost:8000`
- **Backend API (Direct):** `http://localhost:8080`
- **Keycloak Admin Console:** `http://localhost:8081` (`admin` / `admin_password`)
- **Kong Manager GUI:** `http://localhost:8002`
- **Kafka UI:** `http://localhost:8085`
- **HashiCorp Vault:** `http://localhost:8200` (token: `careplus-root-token`)

---

## Demo Accounts

Bootstrapped by `setup-keycloak-rbac.js` for **local development only** (default password: **`password123`**).
Production does not create them (`SEED_DEMO_USERS=false` in `docker-compose.prod.yml`); see `.env.prod.example` for creating first accounts with a temporary password.

| Username | Role(s) | Access Scope |
| :--- | :--- | :--- |
| `admin` | `admin` | Full system administration, accounts, RBAC, audit logs |
| `manager` | `manager` | Staff scheduling, departments, pricing, reports |
| `bs.minh` | `doctor`, `cashier`, `receptionist` | Multi-role account for testing Kong Lua RBAC & clinical-to-billing flow |
| `doctor_an` | `doctor` | Clinical examination, ICD-10 diagnosis, lab orders, prescriptions |
| `nurse_lan` | `nurse` | Vital signs & queue support |
| `tech_duc` | `technician` | Laboratory & paraclinical results |
| `pharm_nga` | `pharmacist` | Pharmacy inventory (FEFO) & dispensation |
| `cashier_thuy` | `cashier` | Billing, insurance/discounts, payments & refunds |
| `receptionist` | `receptionist` | Appointment management, check-in & queue |
| `patient_nam` | `patient` | Patient portal (appointments, medical records, prescriptions) |

---

## Production Deployment & CI/CD

### Docker Compose Production Stack
The production setup in `docker-compose.prod.yml` is tuned to run smoothly on a **4 GB RAM Ubuntu VPS** by consolidating `clinic_db`, `keycloak_db`, and `kong` into a single PostgreSQL 16 container, capping JVM heaps (`-Xmx384m`), auto-initializing Vault/Keycloak/Kong via a one-shot `init-config` container, and serving automatic HTTPS through Caddy:

```bash
cp .env.prod.example .env.prod
docker compose -f docker-compose.prod.yml --env-file .env.prod up -d --build
```

### GitLab CI/CD Pipeline (`.gitlab-ci.yml`)
Automated 3-stage pipeline executed on a self-hosted VPS GitLab Runner:
1. **`test`:** Runs `npm ci && npm run build` (TypeScript + Vite validation) and `mvn -B test-compile` (Java 21 compilation).
2. **`build`:** Builds the multi-stage Docker image and pushes commit-tagged & `latest` images to GitLab Container Registry.
3. **`deploy`:** Pulls the newly built image on the VPS, updates `clinic-app` with zero manual steps, and prunes unused images.

For full step-by-step VM provisioning, firewall rules, SSH tunneling, backup/restore, and rollback procedures, see **[DEPLOY_RUNBOOK.md](DEPLOY_RUNBOOK.md)**.

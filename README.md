# 💳 Wallet Service

A production-ready, high-concurrency digital wallet microservice built with **Spring Boot 3**, **PostgreSQL**, and **Docker**. Supports deposits, withdrawals, balance enquiries, and full transaction history with guaranteed consistency under 1000+ concurrent requests per second.

---

## 📋 Table of Contents

- [Overview](#overview)
- [Features](#features)
- [Tech Stack](#tech-stack)
- [Project Structure](#project-structure)
- [Getting Started](#getting-started)
  - [Prerequisites](#prerequisites)
  - [Run with Docker Compose](#run-with-docker-compose)
  - [Run Locally (without Docker)](#run-locally-without-docker)
- [API Endpoints](#api-endpoints)
- [Swagger UI](#swagger-ui)
- [Concurrency Handling](#concurrency-handling)
- [Error Handling](#error-handling)
- [Environment Variables](#environment-variables)
- [Running Tests](#running-tests)
- [Docker Architecture](#docker-architecture)

---

## Overview

The Wallet Service is a RESTful microservice that manages digital wallets. Each wallet belongs to a single owner, holds a balance in a specified currency, and maintains an immutable ledger of every transaction. The service is designed to handle high-throughput financial operations safely, using database-level locking to prevent race conditions and balance corruption.

---

## Features

| Feature | Description |
|---|---|
| **Create Wallet** | Provision a new wallet for an owner with a zero starting balance |
| **Deposit** | Credit any positive amount to a wallet atomically |
| **Withdraw** | Debit a wallet with an automatic insufficient-funds guard |
| **Balance Check** | Lightweight read-only balance enquiry |
| **Transaction History** | Paginated, immutable ledger of all wallet movements |
| **Idempotency** | Supply a `referenceId` to guarantee exactly-once processing |
| **Concurrency Safety** | Pessimistic row-level locking + optimistic version guard |
| **Schema Migrations** | Versioned Liquibase changesets — no manual SQL required |
| **Health Check** | Spring Actuator `/actuator/health` endpoint |
| **OpenAPI Docs** | Full Swagger UI with request/response examples |

---

## Tech Stack

| Layer | Technology |
|---|---|
| Language | Java 17 |
| Framework | Spring Boot 3.2.5 |
| Persistence | Spring Data JPA + Hibernate 6 |
| Database | PostgreSQL 16 |
| Migrations | Liquibase |
| Validation | Jakarta Bean Validation |
| API Docs | SpringDoc OpenAPI 3 (Swagger UI) |
| Build | Maven 3.9 |
| Containerisation | Docker + Docker Compose |
| Testing | JUnit 5, Mockito, MockMvc, H2 (in-memory) |
| Utilities | Lombok, Jackson |

---

## Project Structure

```
wallet-service/
├── src/
│   ├── main/
│   │   ├── java/com/wallet/
│   │   │   ├── WalletApplication.java          # Spring Boot entry point
│   │   │   ├── config/
│   │   │   │   ├── JacksonConfig.java           # JSON serialisation (dates, BigDecimal)
│   │   │   │   └── OpenApiConfig.java           # Swagger / OpenAPI metadata
│   │   │   ├── controller/
│   │   │   │   ├── WalletController.java        # Full CRUD + deposit/withdraw/history
│   │   │   │   └── WalletOperationController.java # Unified operation endpoint (spec API)
│   │   │   ├── service/
│   │   │   │   ├── WalletService.java           # Service interface (contract)
│   │   │   │   └── impl/
│   │   │   │       └── WalletServiceImpl.java   # Business logic + locking strategy
│   │   │   ├── repository/
│   │   │   │   ├── WalletRepository.java        # JPA repo + pessimistic lock query
│   │   │   │   └── TransactionRepository.java   # JPA repo + idempotency check
│   │   │   ├── entity/
│   │   │   │   ├── Wallet.java                  # Wallet JPA entity (@Version for OCC)
│   │   │   │   ├── Transaction.java             # Immutable transaction ledger entry
│   │   │   │   ├── TransactionType.java         # DEPOSIT | WITHDRAW
│   │   │   │   └── WalletStatus.java            # ACTIVE | SUSPENDED | CLOSED
│   │   │   ├── dto/
│   │   │   │   ├── CreateWalletRequest.java
│   │   │   │   ├── TransactionRequest.java
│   │   │   │   ├── WalletOperationRequest.java
│   │   │   │   ├── WalletResponse.java
│   │   │   │   ├── TransactionResponse.java
│   │   │   │   ├── WalletOperationResponse.java
│   │   │   │   ├── BalanceResponse.java
│   │   │   │   ├── ErrorResponse.java
│   │   │   │   └── OperationType.java
│   │   │   └── exception/
│   │   │       ├── GlobalExceptionHandler.java  # @RestControllerAdvice — all errors
│   │   │       ├── ResourceNotFoundException.java
│   │   │       ├── InsufficientFundsException.java
│   │   │       ├── WalletAlreadyExistsException.java
│   │   │       ├── WalletNotActiveException.java
│   │   │       └── DuplicateTransactionException.java
│   │   └── resources/
│   │       ├── application.yml                  # All config via env vars with defaults
│   │       └── db/changelog/
│   │           ├── db.changelog-master.xml      # Liquibase master include list
│   │           └── changes/
│   │               ├── 001-create-wallet-table.xml
│   │               ├── 002-create-transaction-table.xml
│   │               ├── 003-add-updated-at-trigger.xml
│   │               ├── 004-add-performance-indexes.xml
│   │               └── 005-add-wallet-version-column.xml
│   └── test/
│       ├── java/com/wallet/
│       │   ├── service/WalletServiceTest.java       # Unit tests (Mockito)
│       │   ├── repository/WalletRepositoryTest.java # @DataJpaTest slice
│       │   ├── controller/WalletControllerTest.java # @WebMvcTest slice
│       │   ├── controller/WalletOperationControllerTest.java
│       │   └── concurrency/WalletConcurrencyTest.java # Race condition tests
│       └── resources/
│           ├── application.yml                  # H2 in-memory test config
│           └── db/changelog/db.changelog-test.xml # H2-compatible schema
├── Dockerfile                                   # Multi-stage build
├── docker-compose.yml                           # App + PostgreSQL services
├── .env.example                                 # Environment variable template
├── .dockerignore
├── .gitignore
└── pom.xml
```

---

## Getting Started

### Prerequisites

| Tool | Minimum Version |
|---|---|
| Docker | 24.x |
| Docker Compose | 2.x |
| Java (local run only) | 17 |
| Maven (local run only) | 3.9 |

### Run with Docker Compose

This is the recommended way to run the service. Everything — the app and the database — starts with a single command.

**Step 1 — Create your environment file**

```bash
cp .env.example .env
```

The default `.env.example` values work out of the box for local development. Edit `.env` if you need to change ports or credentials.

**Step 2 — Build and start**

```bash
docker compose up --build
```

Docker will:
1. Build the Spring Boot fat JAR inside a Maven container (Stage 1)
2. Copy the JAR into a minimal JRE image (Stage 2)
3. Start PostgreSQL and wait for it to pass its health check
4. Start the wallet-app once PostgreSQL is healthy
5. Run Liquibase migrations automatically on startup

**Step 3 — Verify**

```bash
# Health check
curl http://localhost:8080/api/actuator/health

# Expected response
{"status":"UP"}
```

**Subsequent starts (no code changes):**

```bash
docker compose up          # reuses cached image — no rebuild
```

**Stop and remove containers (keep database data):**

```bash
docker compose down
```

**Stop and wipe all data:**

```bash
docker compose down -v
```

---

### Run Locally (without Docker)

Requires a running PostgreSQL instance.

```bash
# 1. Create the database
psql -U postgres -c "CREATE DATABASE wallet_db;"

# 2. Set environment variables (or use the defaults in application.yml)
export SPRING_DATASOURCE_URL=jdbc:postgresql://localhost:5432/wallet_db
export SPRING_DATASOURCE_USERNAME=postgres
export SPRING_DATASOURCE_PASSWORD=postgres

# 3. Build and run
mvn spring-boot:run
```

---

## API Endpoints

All endpoints are prefixed with `/api` (the servlet context path).

### Wallet Management — `POST/GET /api/v1/wallets`

| Method | Path | Description | Status Codes |
|---|---|---|---|
| `POST` | `/api/v1/wallets` | Create a new wallet | 201, 400, 409 |
| `GET` | `/api/v1/wallets/{id}` | Get wallet by ID | 200, 404 |
| `GET` | `/api/v1/wallets/owner/{ownerId}` | Get wallet by owner ID | 200, 404 |
| `GET` | `/api/v1/wallets/{id}/balance` | Get balance only | 200, 404 |
| `POST` | `/api/v1/wallets/{id}/deposit` | Deposit funds | 200, 400, 404, 409, 422 |
| `POST` | `/api/v1/wallets/{id}/withdraw` | Withdraw funds | 200, 400, 404, 409, 422 |
| `GET` | `/api/v1/wallets/{id}/transactions` | Paginated transaction history | 200, 404 |

### Unified Operation API — `POST /api/v1/wallet`

| Method | Path | Description | Status Codes |
|---|---|---|---|
| `POST` | `/api/v1/wallet` | DEPOSIT or WITHDRAW (unified) | 200, 400, 404, 409, 422 |
| `GET` | `/api/v1/wallets/{walletId}` | Get balance | 200, 404 |

---

### Request / Response Examples

**Create Wallet**
```json
// POST /api/v1/wallets
// Request
{
  "ownerId": "550e8400-e29b-41d4-a716-446655440000",
  "currency": "USD"
}

// 201 Created
{
  "id": "3fa85f64-5717-4562-b3fc-2c963f66afa6",
  "ownerId": "550e8400-e29b-41d4-a716-446655440000",
  "balance": 0.0000,
  "currency": "USD",
  "status": "ACTIVE",
  "createdAt": "2024-01-15T10:00:00Z",
  "updatedAt": "2024-01-15T10:00:00Z"
}
```

**Deposit**
```json
// POST /api/v1/wallets/3fa85f64-5717-4562-b3fc-2c963f66afa6/deposit
// Request
{
  "amount": 1000.00,
  "description": "Salary payment",
  "referenceId": "payroll-jan-2024"
}

// 200 OK
{
  "id": "7c9e6679-7425-40de-944b-e07fc1f90ae7",
  "walletId": "3fa85f64-5717-4562-b3fc-2c963f66afa6",
  "type": "DEPOSIT",
  "amount": 1000.0000,
  "balanceAfter": 1000.0000,
  "currency": "USD",
  "description": "Salary payment",
  "referenceId": "payroll-jan-2024",
  "createdAt": "2024-01-15T10:30:00Z"
}
```

**Withdraw**
```json
// POST /api/v1/wallets/3fa85f64-5717-4562-b3fc-2c963f66afa6/withdraw
// Request
{
  "amount": 200.00,
  "description": "Rent payment"
}

// 200 OK
{
  "id": "a1b2c3d4-e5f6-7890-abcd-ef1234567890",
  "walletId": "3fa85f64-5717-4562-b3fc-2c963f66afa6",
  "type": "WITHDRAW",
  "amount": 200.0000,
  "balanceAfter": 800.0000,
  "currency": "USD",
  "description": "Rent payment",
  "referenceId": null,
  "createdAt": "2024-01-15T11:00:00Z"
}
```

**Unified Operation**
```json
// POST /api/v1/wallet
// Request
{
  "walletId": "3fa85f64-5717-4562-b3fc-2c963f66afa6",
  "operationType": "DEPOSIT",
  "amount": 500
}

// 200 OK
{
  "walletId": "3fa85f64-5717-4562-b3fc-2c963f66afa6",
  "operationType": "DEPOSIT",
  "amount": 500.0000,
  "balance": 1300.0000,
  "currency": "USD",
  "transactionId": "b2c3d4e5-f6a7-8901-bcde-f12345678901",
  "processedAt": "2024-01-15T12:00:00Z"
}
```

---

## Swagger UI

Once the application is running, open your browser:

| URL | Description |
|---|---|
| `http://localhost:8080/api/swagger-ui.html` | Interactive Swagger UI |
| `http://localhost:8080/api/api-docs` | Raw OpenAPI 3 JSON spec |

The Swagger UI lets you execute every API call directly from the browser with pre-filled example values.

---

## Concurrency Handling

This is the most critical aspect of any financial service. The wallet service uses a **two-layer defence** to guarantee balance consistency under high concurrency.

### Layer 1 — Pessimistic Locking (Primary Guard)

Every deposit and withdrawal acquires a **PostgreSQL row-level `SELECT … FOR UPDATE` lock** on the wallet row before reading or modifying the balance.

```
Thread 1 (deposit $100)  ──┐
Thread 2 (withdraw $50)  ──┤──► SELECT … FOR UPDATE  ──► update balance ──► COMMIT
Thread 3 (deposit $200)  ──┘         ↑
                                 queue here
                              (DB serialises access)
```

This is implemented in `WalletRepository`:

```java
@Lock(LockModeType.PESSIMISTIC_WRITE)
@Query("SELECT w FROM Wallet w WHERE w.id = :id")
Optional<Wallet> findByIdWithLock(@Param("id") UUID id);
```

**Why this works at 1000 RPS:**
- The lock is held only for the duration of the balance update — typically microseconds
- PostgreSQL queues waiting transactions efficiently at the storage engine level
- No application-level synchronisation (`synchronized`, `ReentrantLock`) is needed
- Scales horizontally — multiple app instances all contend at the DB level, not in JVM memory

### Layer 2 — Optimistic Locking (Safety Net)

The `Wallet` entity carries a `@Version` column:

```java
@Version
@Column(nullable = false)
private Long version;
```

Hibernate increments this counter on every `UPDATE`. If two transactions somehow both pass the pessimistic lock (e.g. due to lock timeout misconfiguration), the second commit will throw `ObjectOptimisticLockingFailureException`. The global exception handler catches this and returns **HTTP 409** with a retry message.

### Layer 3 — Idempotency

Callers can supply a `referenceId` on any deposit or withdrawal. The service checks for an existing transaction with the same `(walletId, referenceId)` pair before processing. A unique partial index in the database enforces this at the storage level as a final backstop.

### Transaction Isolation

All write operations use `Isolation.READ_COMMITTED` (PostgreSQL's default). The `FOR UPDATE` lock provides the serialisation guarantee — a higher isolation level like `SERIALIZABLE` would add overhead without additional safety given the explicit locking.

---

## Error Handling

All errors follow a consistent JSON format:

```json
{
  "status": 422,
  "message": "Human-readable error description",
  "errors": { "fieldName": "field-level message" },
  "timestamp": "2024-01-15T10:30:00Z"
}
```

The `errors` field is only present for validation failures (HTTP 400). All other errors omit it.

### Error Reference

| HTTP Status | Exception | Trigger |
|---|---|---|
| `400 Bad Request` | `MethodArgumentNotValidException` | Bean validation failure (missing/invalid fields) |
| `400 Bad Request` | `IllegalArgumentException` | Amount ≤ 0 passed to service layer |
| `400 Bad Request` | `HttpMessageNotReadableException` | Malformed JSON body |
| `404 Not Found` | `ResourceNotFoundException` | Wallet ID or owner ID does not exist |
| `409 Conflict` | `WalletAlreadyExistsException` | Creating a second wallet for the same owner |
| `409 Conflict` | `DuplicateTransactionException` | `referenceId` already processed for this wallet |
| `409 Conflict` | `ObjectOptimisticLockingFailureException` | Concurrent update version mismatch — retry |
| `422 Unprocessable Entity` | `InsufficientFundsException` | Withdrawal amount exceeds current balance |
| `422 Unprocessable Entity` | `WalletNotActiveException` | Operation on a SUSPENDED or CLOSED wallet |
| `500 Internal Server Error` | `Exception` | Unexpected server-side error |

---

## Environment Variables

All configuration is externalised. Copy `.env.example` to `.env` and adjust as needed.

| Variable | Default | Description |
|---|---|---|
| `POSTGRES_DB` | `wallet_db` | PostgreSQL database name |
| `POSTGRES_USER` | `wallet_user` | PostgreSQL username |
| `POSTGRES_PASSWORD` | `wallet_secret` | PostgreSQL password |
| `POSTGRES_PORT` | `5432` | Host port for PostgreSQL |
| `APP_PORT` | `8080` | Host port for the application |
| `HIKARI_MAX_POOL_SIZE` | `10` | Maximum JDBC connection pool size |
| `HIKARI_MIN_IDLE` | `2` | Minimum idle connections in pool |
| `SHOW_SQL` | `false` | Log SQL statements (set `true` for debugging) |
| `LOG_LEVEL_APP` | `INFO` | Log level for `com.wallet` package |
| `LOG_LEVEL_SPRING` | `WARN` | Log level for Spring Framework |
| `TZ` | `UTC` | JVM and container timezone |

---

## Running Tests

```bash
# All tests (unit + integration + concurrency)
mvn test

# Only unit tests (fast — no Spring context)
mvn test -Dtest="WalletServiceTest"

# Only repository slice tests
mvn test -Dtest="WalletRepositoryTest"

# Only controller tests
mvn test -Dtest="WalletControllerTest,WalletOperationControllerTest"

# Only concurrency tests
mvn test -Dtest="WalletConcurrencyTest"
```

Tests use an **H2 in-memory database** in PostgreSQL compatibility mode — no external database required.

### Test Coverage Summary

| Test Class | Type | What It Covers |
|---|---|---|
| `WalletServiceTest` | Unit (Mockito) | All business logic branches, every exception path |
| `WalletRepositoryTest` | `@DataJpaTest` | Pessimistic lock query, idempotency index, pagination |
| `WalletControllerTest` | `@WebMvcTest` | All endpoints, HTTP status codes, validation errors |
| `WalletOperationControllerTest` | `@WebMvcTest` | Unified operation endpoint, all error cases |
| `WalletConcurrencyTest` | `@SpringBootTest` | 50 concurrent deposits/withdrawals — no lost updates |

---

## Docker Architecture

```
┌──────────────────────────────────────────────────┐
│                  wallet-network                   │
│                  (bridge driver)                  │
│                                                   │
│  ┌─────────────────┐      ┌──────────────────┐   │
│  │   wallet-app    │─────▶│    postgres       │   │
│  │                 │      │                  │   │
│  │  Spring Boot    │      │  PostgreSQL 16   │   │
│  │  Port: 8080     │      │  Port: 5432      │   │
│  │                 │      │                  │   │
│  │  Health: wget   │      │  Health:         │   │
│  │  /actuator/     │      │  pg_isready      │   │
│  │  health         │      │                  │   │
│  └─────────────────┘      └──────────────────┘   │
│          │                         │              │
└──────────┼─────────────────────────┼──────────────┘
           │ host:8080               │ host:5432
           ▼                         ▼
       Browser /                  pgAdmin /
       API Client                   psql
```

### Dockerfile (Multi-Stage Build)

The Dockerfile uses two stages to keep the final image small and secure:

**Stage 1 — Build (`maven:3.9.6-eclipse-temurin-17-alpine`)**
- Copies `pom.xml` first and runs `mvn dependency:go-offline`
- This layer is cached by Docker — only invalidated when `pom.xml` changes
- Then copies source code and builds the fat JAR with `mvn package -DskipTests`

**Stage 2 — Runtime (`eclipse-temurin:17-jre-alpine`)**
- Copies only the fat JAR from Stage 1 — no Maven, no source code, no JDK
- Creates a non-root `wallet` user for security
- Sets JVM flags optimised for containers:
  - `-XX:+UseContainerSupport` — respects cgroup CPU/memory limits
  - `-XX:MaxRAMPercentage=75.0` — uses 75% of container memory for heap
  - `-XX:+ExitOnOutOfMemoryError` — fails fast instead of degrading silently

**Result:** Final image is ~120 MB vs ~400 MB for a JDK-based image.

### docker-compose.yml

| Feature | Implementation |
|---|---|
| Startup order | `depends_on: condition: service_healthy` — app waits for PostgreSQL `pg_isready` |
| Data persistence | Named volume `postgres_data` — survives `docker compose down` |
| Config injection | All values from `.env` — no rebuild needed for config changes |
| Auto-restart | `restart: unless-stopped` — recovers from crashes automatically |
| Network isolation | Dedicated `wallet-network` bridge — containers not exposed to host network |
| Health checks | PostgreSQL: `pg_isready` every 10s; App: `wget /actuator/health` every 15s |
